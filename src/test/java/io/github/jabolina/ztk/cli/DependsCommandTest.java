package io.github.jabolina.ztk.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.jabolina.ztk.CliHarness;
import io.github.jabolina.ztk.CliHarness.Result;
import io.github.jabolina.ztk.TestTaskwarrior;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Ordering tasks from the command line: which tasks must land before a task.
 */
class DependsCommandTest {

   private static final JsonMapper JSON = JsonMapper.shared();

   @TempDir
   Path root;

   TestTaskwarrior taskwarrior;

   String writeSpec;
   String fixBug;

   @BeforeEach
   void setUp() {
      taskwarrior = TestTaskwarrior.create(root);
      taskwarrior.task("add", "Write spec", "project:Alpha");
      taskwarrior.task("add", "Fix bug", "project:Alpha");
      taskwarrior.task("add", "Write demo", "project:Alpha");
      writeSpec = taskwarrior.task("_get", "1.uuid");
      fixBug = taskwarrior.task("_get", "2.uuid");
   }

   @Test
   void dependsMakesATaskWaitForOthersAddingToWhatItAlreadyWaitsFor() {
      Result first = run("depends", "3", "1");

      assertThat(first.exitCode()).as(first.err()).isZero();
      JsonNode printed = JSON.readTree(first.out());
      assertThat(printed.path("description").asString()).isEqualTo("Write demo");
      assertThat(printed.path("depends")).extracting(JsonNode::asString).containsExactly(writeSpec);
      assertThat(printed.path("blocked").asBoolean()).isTrue();

      // Another call adds to the tasks it waits for, it does not replace them; a UUID works as well as an ID.
      Result second = run("depends", "3", fixBug);

      assertThat(second.exitCode()).as(second.err()).isZero();
      assertThat(task("3").path("depends")).extracting(JsonNode::asString).containsExactlyInAnyOrder(writeSpec, fixBug);
   }

   @Test
   void dependsDropStopsWaitingForSomeAndClearForAll() {
      run("depends", "3", "1", "2");

      Result dropped = run("depends", "3", "--drop", "1");

      assertThat(dropped.exitCode()).as(dropped.err()).isZero();
      assertThat(JSON.readTree(dropped.out()).path("depends")).extracting(JsonNode::asString).containsExactly(fixBug);

      Result cleared = run("depends", "3", "--clear");

      assertThat(cleared.exitCode()).as(cleared.err()).isZero();
      JsonNode task = JSON.readTree(cleared.out());
      assertThat(task.path("depends")).isEmpty();
      assertThat(task.path("blocked").asBoolean()).isFalse();
   }

   @Test
   void aTaskWaitingOnlyForCompletedTasksIsNotBlocked() {
      run("depends", "3", "1");
      taskwarrior.task("rc.confirmation=off", "1", "done");

      // Completing task 1 renumbers the others: Write demo is now task 2.
      JsonNode task = task("2");

      // The dependency is kept, but it has landed.
      assertThat(task.path("depends")).extracting(JsonNode::asString).containsExactly(writeSpec);
      assertThat(task.path("blocked").asBoolean()).isFalse();
   }

   @Test
   void infoShowsWhatMustStillLandFirstOnTerminal() {
      run("depends", "3", "1", "2");
      taskwarrior.task("rc.confirmation=off", "2", "done");

      Result result = CliHarness.run(taskwarrior.environment(), true, "info", "2");

      assertThat(result.exitCode()).as(result.err()).isZero();
      assertThat(result.out()).contains("Waits for: Task 1 ('Write spec')")
            .doesNotContain("Fix bug");
   }

   @Test
   void dependsOnAnUnknownTaskChangesNothing() {
      run("depends", "3", "1");

      Result result = run("depends", "3", "2", "42");

      assertThat(result.exitCode()).isEqualTo(2);
      assertThat(result.err()).contains("Task 42 not found", "ztk list");
      assertThat(task("3").path("depends")).extracting(JsonNode::asString).containsExactly(writeSpec);
   }

   @Test
   void dependsRefusesACircularOrder() {
      run("depends", "3", "1");

      Result result = run("depends", "1", "3");

      // Taskwarrior refuses it, and says why.
      assertThat(result.exitCode()).isEqualTo(4);
      assertThat(result.err()).contains("Circular dependency");
      assertThat(task("1").path("depends")).isEmpty();
   }

   @Test
   void dependsWithoutAChangeShowsHowToAskForOne() {
      Result result = run("depends", "3");

      assertThat(result.exitCode()).isEqualTo(1);
      assertThat(result.err()).contains("ztk depends 3 <task…>", "--drop", "--clear");
   }

   @Test
   void dependsClearTakesNoTasks() {
      run("depends", "3", "1");

      Result result = run("depends", "3", "2", "--clear");

      assertThat(result.exitCode()).isEqualTo(1);
      assertThat(result.err()).contains("--clear");
      assertThat(task("3").path("depends")).extracting(JsonNode::asString).containsExactly(writeSpec);
   }

   @Test
   void addTakesTheTasksToWaitFor() {
      Result result = run("add", "Ship release", "project:Alpha", "depends:1,2");

      assertThat(result.exitCode()).as(result.err()).isZero();
      assertThat(task("4").path("depends")).extracting(JsonNode::asString).containsExactlyInAnyOrder(writeSpec, fixBug);
      assertThat(task("4").path("blocked").asBoolean()).isTrue();
   }

   @Test
   void weekShowsWhatEachTaskDependsOnOnTerminal() {
      taskwarrior.task("3", "modify", "+week", "depends:1");

      Result result = CliHarness.run(taskwarrior.environment(), true, "--human", "week");

      assertThat(result.exitCode()).as(result.err()).isZero();
      assertThat(result.out()).contains("Depends");
   }

   private JsonNode task(String reference) {
      return JSON.readTree(run("info", reference).out());
   }

   private Result run(String... args) {
      return CliHarness.run(taskwarrior.environment(), false, args);
   }
}
