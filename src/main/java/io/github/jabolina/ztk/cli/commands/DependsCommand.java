package io.github.jabolina.ztk.cli.commands;

import java.util.List;

import org.aesh.command.Command;
import org.aesh.command.CommandDefinition;
import org.aesh.command.CommandResult;
import org.aesh.command.option.Argument;
import org.aesh.command.option.Arguments;
import org.aesh.command.option.CompletionFallback;
import org.aesh.command.option.Option;
import org.aesh.command.option.OptionList;

import io.github.jabolina.ztk.ZtkException;
import io.github.jabolina.ztk.cli.ZtkInvocation;
import io.github.jabolina.ztk.cli.completers.TaskCompleter;
import io.github.jabolina.ztk.taskwarrior.Task;

/**
 * {@code ztk depends}: orders tasks, by making a task wait for the tasks that must land before it, and prints it.
 *
 * <p>
 * The task keeps waiting for the tasks it already depended on. A blocked task drops in {@code ztk list}, and the tasks
 * it waits for rise.
 * </p>
 *
 * <pre>
 * ztk depends 7 3
 * ztk depends 7 3 5
 * ztk depends 7 --drop 3
 * ztk depends 7 --clear
 * </pre>
 *
 * @since 1.0
 * @author José Bolina
 */
@CommandDefinition(name = "depends", description = "Make a task wait for the tasks that must land before it", generateHelp = true)
public class DependsCommand implements Command<ZtkInvocation> {

   @Argument(description = "The task that waits, by ID or UUID", required = true, completer = TaskCompleter.class,
         completeFallback = CompletionFallback.NONE)
   String reference;

   @Arguments(description = "The tasks that must land first, by ID or UUID", completer = TaskCompleter.class,
         completeFallback = CompletionFallback.NONE)
   List<String> added;

   @OptionList(description = "Stop waiting for these tasks, comma-separated IDs or UUIDs, e.g., '3,5'",
         completer = TaskCompleter.class)
   List<String> drop;

   @Option(description = "Wait for no task", hasValue = false)
   boolean clear;

   @Override
   public CommandResult execute(ZtkInvocation invocation) {
      // Both remain null when not given.
      List<String> adding = added == null ? List.of() : added;
      List<String> dropping = drop == null ? List.of() : drop;
      Task task = change(invocation, adding, dropping);
      StringBuilder human = new StringBuilder(task.label()).append(System.lineSeparator());
      InfoCommand.waitsFor(invocation, task, human);
      if (!task.blocked()) {
         human.append("  Waits for no task.").append(System.lineSeparator());
      }
      invocation.result(human.toString(), task.writeJson(invocation.jsonResult()));
      return CommandResult.SUCCESS;
   }

   /**
    * Applies the change asked for.
    *
    * @param invocation the running command.
    * @param adding the tasks to start waiting for.
    * @param dropping the tasks to stop waiting for.
    * @return the task after the change.
    * @throws ZtkException with {@link ZtkException.Kind#USAGE} when no change is asked for, or {@code --clear} is
    *                      given with tasks.
    */
   private Task change(ZtkInvocation invocation, List<String> adding, List<String> dropping) {
      if (clear) {
         if (!adding.isEmpty() || !dropping.isEmpty()) {
            throw ZtkException.usage("--clear removes every dependency; it takes no tasks."
                  + System.lineSeparator()
                  + "Run 'ztk depends " + reference + " --clear', then 'ztk depends " + reference + " <task…>'.");
         }
         return invocation.context().tasks().clearDepends(reference);
      }
      if (adding.isEmpty() && dropping.isEmpty()) {
         throw ZtkException.usage("Name the tasks that must land before task " + reference + "."
               + System.lineSeparator()
               + "Run 'ztk depends " + reference + " <task…>', 'ztk depends " + reference + " --drop <task,…>' or 'ztk depends "
               + reference + " --clear'.");
      }
      return invocation.context().tasks().depend(reference, adding, dropping);
   }
}
