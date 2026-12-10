package dev.dataclean.run;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.launch.JobOperator;

class RunDispatcherTest {
    @Test
    void marksTheRunFailedWhenTheJobCannotBeLaunched() throws Exception {
        UUID id = UUID.randomUUID();
        var dataSource = mock(DataSource.class);
        var connection = mock(Connection.class);
        var lock = mock(PreparedStatement.class);
        var lockResult = mock(ResultSet.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenReturn(lock);
        when(lock.executeQuery()).thenReturn(lockResult);
        when(lockResult.next()).thenReturn(true);
        when(lockResult.getBoolean(1)).thenReturn(true);

        var runs = mock(RunStore.class);
        when(runs.pending()).thenReturn(List.of(id));
        when(runs.markRunning(id)).thenReturn(true);

        var operator = mock(JobOperator.class);
        doThrow(new IllegalStateException("job repository unavailable")).when(operator).start(any(Job.class), any());

        new RunDispatcher(dataSource, runs, operator, mock(Job.class), 5L).dispatch();

        verify(runs).launchFailed(id, RunDispatcher.MAX_LAUNCH_ATTEMPTS, 5L, "Validation could not be launched");
        verify(runs, never()).fail(any(), anyString());
    }
}
