package io.github.jabolina.ztk.tasks;

import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import io.github.jabolina.ztk.ZtkException;
import io.github.jabolina.ztk.configuration.Configuration;
import io.github.jabolina.ztk.taskwarrior.Report;
import io.github.jabolina.ztk.taskwarrior.Status;
import io.github.jabolina.ztk.taskwarrior.Task;
import io.github.jabolina.ztk.taskwarrior.TaskStore;

/**
 * The task use cases offered by ztk.
 *
 * <p>
 * Each operation is complete on its own: callers never coordinate Taskwarrior and the knowledge base themselves.
 * Adding a task, for example, also creates its note and links the two.
 * </p>
 *
 * @since 1.0
 * @author José Bolina
 */
public final class Tasks {

   // Taskwarrior attribute assigning the project. Only the full name is accepted, not abbreviations like "pro:".
   private static final String PROJECT = "project:";

   // An ad hoc report: Taskwarrior accepts report definitions as rc overrides, so the user's .taskrc needs none.
   private static final List<String> WEEK_REPORT = List.of(
         // The issue column needs its UDA defined. Only the type is set, so a label from the user's .taskrc is kept.
         "rc.uda.issue.type=string",
         // The depends column lists the IDs of the tasks that must land first.
         "rc.report.weekview.columns=id,start.age,project,issue,depends,description",
         "rc.report.weekview.labels=ID,Active,Project,Issue,Depends,Description",
         "rc.color.tag.review=bold blue");

   private final Configuration configuration;
   private final TaskStore store;
   private final TaskNotes notes;

   /**
    * Creates the task use cases.
    *
    * @param configuration the effective configuration, providing the knowledge base root.
    * @param store the task store.
    * @param clock the clock for note names and creation dates.
    */
   public Tasks(Configuration configuration, TaskStore store, Clock clock) {
      this.configuration = configuration;
      this.store = store;
      this.notes = new TaskNotes(configuration, clock);
   }

   /**
    * Adds a task and creates its note.
    *
    * @param words the description words and Taskwarrior attributes, e.g. {@code "fix", "bug", "project:Alpha"}.
    * @return the created task, linked to its new note.
    * @throws ZtkException with {@link ZtkException.Kind#VALIDATION} when the words do not assign a project. Nothing is
    *                      written in that case.
    */
   public TaskNote add(List<String> words) {
      requireProject(words);

      Task task = store.add(words);
      Path note = linkedNote(task);
      // Re-read: the task returned by add() predates the note link.
      return new TaskNote(store.get(task.uuid()), note);
   }

   /**
    * Starts working on a task: starts it in Taskwarrior and moves it from review to the current week.
    *
    * @param reference the task ID or UUID.
    * @return the started task, as stored by Taskwarrior, with its note.
    * @throws ZtkException with {@link ZtkException.Kind#NOT_FOUND} when no task has that ID or UUID.
    */
   public TaskNote start(String reference) {
      Task task = store.get(reference);
      requireNoOtherActive(task);
      Path note = linkedNote(task);
      List<String> week = List.of("+week", "-review");
      if (task.active()) {
         // It requires a distinction between starting a task which is already started.
         store.modify(task, week);
      } else {
         store.start(task, week);
      }
      // Re-read: starting changes the tags and the start time.
      return new TaskNote(store.get(task.uuid()), note);
   }

   /**
    * Stops working on every active task.
    *
    * @return the stopped tasks, as stored by Taskwarrior after stopping. Empty when no task was active.
    */
   public List<Task> stop() {
      List<Task> stopped = new ArrayList<>();
      // Usually a single task, but plain Taskwarrior can start several.
      for (Task active : store.query("+ACTIVE")) {
         store.stop(active);
         // Re-read: stopping removes the start time.
         stopped.add(store.get(active.uuid()));
      }
      return stopped;
   }

   /**
    * Lists the tasks being worked on.
    *
    * @return the active tasks. Usually one, empty when no task is active.
    */
   public List<Task> current() {
      return store.query("+ACTIVE");
   }

   /**
    * Lists the tasks planned for the week, including those waiting for review.
    *
    * @param project the project to list, including its subprojects, or {@code null} for every project.
    * @return the week's pending tasks and their table. The table is empty when the week has no tasks.
    */
   public Listing week(String project) {
      List<String> filter = filter(project, "status:pending", "+week");
      List<String> arguments = new ArrayList<>(WEEK_REPORT);
      arguments.addAll(filter);
      return new Listing(store.query(filter.toArray(String[]::new)), new Report("weekview", arguments));
   }

   /**
    * Plans the week: puts tasks in it and takes tasks out of it, without starting or stopping any.
    *
    * <p>
    * Every task is checked before any is changed, so a rejected call leaves the week as it was. A task under review
    * keeps its review tag when put in the week.
    * </p>
    *
    * @param added   the IDs or UUIDs of the tasks to put in the week.
    * @param dropped the IDs or UUIDs of the tasks to take out of the week.
    * @throws ZtkException with {@link ZtkException.Kind#NOT_FOUND} when no task has one of the IDs or UUIDs.
    * @throws ZtkException with {@link ZtkException.Kind#VALIDATION} when a task to put in the week is completed or
    *                      deleted, or when a task is both put in and taken out.
    */
   public void changeWeek(List<String> added, List<String> dropped) {
      List<Task> adding = added.stream().map(store::get).toList();
      List<Task> dropping = dropped.stream().map(store::get).toList();
      for (Task task : adding) {
         if (!task.open()) {
            throw ZtkException.validation(task.label() + " is " + task.status().label()
                  + ", only open tasks can be put in the week."
                  + System.lineSeparator()
                  + "Run 'ztk week --add' again without it.");
         }
         if (dropping.stream().anyMatch(other -> other.uuid().equals(task.uuid()))) {
            throw ZtkException.validation(task.label() + " is given to both --add and --drop."
                  + System.lineSeparator()
                  + "Run 'ztk week' again with the task in only one of them.");
         }
      }
      adding.forEach(task -> store.modify(task, List.of("+week")));
      dropping.forEach(task -> store.modify(task, List.of("-week")));
   }

   /**
    * Lists the pending tasks that are not waiting, most urgent first.
    *
    * @param project the project to list, including its subprojects, or {@code null} for every project.
    * @return the tasks and the report showing them.
    */
   public Listing list(String project) {
      List<String> filter = filter(project, "status:pending", "-WAITING");
      // The user's own next report, so its columns and sorting are kept.
      List<String> arguments = new ArrayList<>(filter);
      // The next report is limited to one screen by default (limit:page), which silently hides tasks.
      arguments.add("limit:none");
      return new Listing(store.query(filter.toArray(String[]::new)), new Report("next", arguments));
   }

   /**
    * Hands a task over for review: stops working on it and tags it for review in the current week.
    *
    * @param reference the task ID or UUID.
    * @return the reviewed task, as stored by Taskwarrior.
    * @throws ZtkException with {@link ZtkException.Kind#NOT_FOUND} when no task has that ID or UUID.
    */
   public Task review(String reference) {
      Task task = store.get(reference);
      // Taskwarrior refuses to stop a task that is not started.
      if (task.active())
         store.stop(task);
      store.modify(task, List.of("+week", "+review"));
      // Re-read: stopping removes the start time and the tags changed.
      return store.get(task.uuid());
   }

   /**
    * Completes a task and takes it out of the current week, stopping it first if it is active.
    *
    * @param reference the task ID or UUID.
    * @return the completed task, as stored by Taskwarrior. Completed tasks leave the working set, so its ID is
    *         {@code 0}.
    * @throws ZtkException with {@link ZtkException.Kind#NOT_FOUND} when no task has that ID or UUID.
    * @throws ZtkException with {@link ZtkException.Kind#VALIDATION} when the task is already completed.
    */
   public Task done(String reference) {
      Task task = store.get(reference);
      if (task.status() == Status.COMPLETED) {
         throw ZtkException.validation(task.label() + " is already completed, nothing to do."
               + System.lineSeparator()
               + "To reopen it, run 'task " + task.uuid() + " modify status:pending'.");
      }
      // One command: Taskwarrior stops an active task when completing it, and applies the modification atomically.
      store.done(task, List.of("-week"));
      return store.get(task.uuid());
   }

   /**
    * Changes which tasks must land before a task.
    *
    * <p>
    * Every task is read before anything changes, so an unknown task changes nothing. The task keeps waiting for the
    * tasks it already depended on and does not drop.
    * </p>
    *
    * @param reference the task ID or UUID.
    * @param added the IDs or UUIDs of the tasks it starts waiting for.
    * @param dropped the IDs or UUIDs of the tasks it stops waiting for.
    * @return the task, as stored by Taskwarrior after the change.
    * @throws ZtkException with {@link ZtkException.Kind#NOT_FOUND} when no task has one of the references.
    * @throws ZtkException with {@link ZtkException.Kind#TASKWARRIOR} when Taskwarrior refuses the order, e.g. a task
    *                      depending on itself or a circular dependency.
    */
   public Task depend(String reference, List<String> added, List<String> dropped) {
      Task task = store.get(reference);
      List<String> modifications = new ArrayList<>();
      // By UUID: working-set IDs may shift between reading the tasks and changing this one.
      for (String other : added) {
         modifications.add("depends:" + store.get(other).uuid());
      }
      for (String other : dropped) {
         modifications.add("depends:-" + store.get(other).uuid());
      }
      store.modify(task, modifications);
      return store.get(task.uuid());
   }

   /**
    * Lists the tasks that must still land before a task.
    *
    * @param task the task.
    * @return the tasks it depends on that are still to do, in Taskwarrior's export order; empty when it is not blocked.
    */
   public List<Task> waitsFor(Task task) {
      // Not blocked: every task it depends on has landed, so Taskwarrior is not asked.
      if (!task.blocked()) {
         return List.of();
      }
      // A filter of several UUIDs matches any of them.
      return store.query(task.depends().toArray(String[]::new)).stream()
            .filter(Task::open)
            .toList();
   }

   /**
    * Makes a task wait for no other task.
    *
    * @param reference the task ID or UUID.
    * @return the task, as stored by Taskwarrior after the change.
    * @throws ZtkException with {@link ZtkException.Kind#NOT_FOUND} when no task has that ID or UUID.
    */
   public Task clearDepends(String reference) {
      Task task = store.get(reference);
      // An empty value removes every dependency.
      store.modify(task, List.of("depends:"));
      return store.get(task.uuid());
   }

   /**
    * Returns the task's note, finding or creating it and linking it to the task when the task has none.
    *
    * @param task the task, as stored by Taskwarrior.
    * @return the absolute path of the task's note.
    * @throws ZtkException with {@link ZtkException.Kind#VALIDATION} when the note must be created and the task has no
    *                      project. Neither the note nor the link is written in that case.
    */
   private Path linkedNote(Task task) {
      if (task.note().isPresent()) {
         // Already linked: the note attribute is relative to the knowledge base.
         return configuration.dataLocation().resolve(task.note().get());
      }

      Path note = notes.findOrCreate(task);
      // Linked, so the next lookup does not search the knowledge base again.
      store.setNote(task, configuration.dataLocation().relativize(note));
      return note;
   }

   /**
    * Builds a Taskwarrior filter, optionally narrowed to a project.
    *
    * @param project the project to select, including its subprojects, or {@code null} for every project.
    * @param terms the filter terms that are always applied, e.g. {@code "status:pending", "+week"}.
    * @return a mutable filter, so callers can append report-only terms.
    */
   private static List<String> filter(String project, String... terms) {
      List<String> filter = new ArrayList<>(List.of(terms));
      if (project != null) {
         // Taskwarrior matches the start of the name: "Alpha" also selects "Alpha.Ui".
         filter.add(PROJECT + project);
      }
      return filter;
   }

   /**
    * Ensures the words assign a non-empty project, since a task note lives in its project folder.
    *
    * @param words the words given to {@link #add(List)}.
    * @throws ZtkException with {@link ZtkException.Kind#VALIDATION} when no word is {@code project:<name>}.
    */
   private static void requireProject(List<String> words) {
      for (String word : words) {
         if (word.startsWith(PROJECT) && word.length() > PROJECT.length()) {
            return;
         }
      }
      throw ZtkException.validation("A task needs a project: add project:<name>, e.g. ztk add \"Fix bug\" project:Alpha");
   }

   /**
    * Ensures no task other than the given one is being worked on, since only one task is active at a time.
    *
    * @param task the task about to be started.
    * @throws ZtkException with {@link ZtkException.Kind#VALIDATION} when another task is active, naming it and the
    *                      commands that release it.
    */
   private void requireNoOtherActive(Task task) {
      for (Task active : store.query("+ACTIVE")) {
         // The task itself may already be active: starting it again is allowed.
         if (!active.uuid().equals(task.uuid())) {
            throw ZtkException.validation("Cannot start " + task.label() + ": " + active.label() + " is currently active."
                  + System.lineSeparator()
                  + "Run 'ztk stop' to pause it, or 'ztk done " + active.id() + "' to complete it, then start again.");
         }
      }
   }
}
