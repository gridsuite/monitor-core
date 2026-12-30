package org.gridsuite.monitor.worker.server.orchestrator;

import org.gridsuite.monitor.worker.server.core.exceptions.ProcessCancelledException;
import org.gridsuite.monitor.worker.server.core.exceptions.WorkerShutdownException;
import org.junit.jupiter.api.Test;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.support.StaticApplicationContext;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TaskManagerTest {

    private final TaskManager taskManager = new TaskManager();

    @Test
    void registerExecutionDuringShutdownThrows() {
        taskManager.onContextClosed(new ContextClosedEvent(new StaticApplicationContext()));
        assertThat(taskManager.isShuttingDown()).isTrue();
        UUID executionId = UUID.randomUUID();
        assertThatThrownBy(() -> taskManager.registerExecution(executionId))
            .isInstanceOf(WorkerShutdownException.class);
    }

    @Test
    void isShuttingDownFalseByDefault() {
        assertThat(taskManager.isShuttingDown()).isFalse();
    }

    @Test
    void runComputationThrowsShutdownOnCancel() throws Exception {
        UUID id = UUID.randomUUID();
        taskManager.registerExecution(id);
        CountDownLatch started = new CountDownLatch(1);
        CompletableFuture<Integer> blocker = new CompletableFuture<>();

        CompletableFuture<Void> runner = CompletableFuture.runAsync(() ->
            taskManager.runComputation(id, () -> {
                started.countDown();
                return blocker;
            })
        );
        assertThat(started.await(1, TimeUnit.SECONDS)).isTrue();
        blocker.cancel(true);
        assertThatThrownBy(runner::join).hasCauseInstanceOf(WorkerShutdownException.class);
    }

    @Test
    void onContextClosedInterruptsRunningFuture() throws Exception {
        UUID id = UUID.randomUUID();
        taskManager.registerExecution(id);
        CountDownLatch started = new CountDownLatch(1);
        CompletableFuture<Integer> blocker = new CompletableFuture<>();

        CompletableFuture.runAsync(() ->
            taskManager.runComputation(id, () -> {
                started.countDown();
                return blocker;
            })
        );

        assertThat(started.await(1, TimeUnit.SECONDS)).isTrue();
        taskManager.onContextClosed(new ContextClosedEvent(new StaticApplicationContext()));
        assertThat(blocker).isCancelled();
        assertThat(taskManager.isShuttingDown()).isTrue();
    }

    @Test
    void userCancelFollowedByContextClosureThrowsCancelled() throws Exception {
        UUID id = UUID.randomUUID();
        taskManager.registerExecution(id);
        CountDownLatch started = new CountDownLatch(1);
        CompletableFuture<Integer> blocker = new CompletableFuture<>();

        CompletableFuture<Void> runner = CompletableFuture.runAsync(() ->
            taskManager.runComputation(id, () -> {
                started.countDown();
                return blocker;
            })
        );
        assertThat(started.await(1, TimeUnit.SECONDS)).isTrue();
        taskManager.cancelTask(id);
        taskManager.onContextClosed(new ContextClosedEvent(new StaticApplicationContext()));
        assertThatThrownBy(runner::join).hasCauseInstanceOf(ProcessCancelledException.class);
    }
}
