package com.zhoushuo.eaqb.question.bank.biz.service.impl;

import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionImportBatchDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionImportTempDOMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuestionImportBatchCleanupSchedulerTest {

    @Mock
    private QuestionImportBatchDOMapper questionImportBatchDOMapper;

    @Mock
    private QuestionImportTempDOMapper questionImportTempDOMapper;

    @InjectMocks
    private QuestionImportBatchCleanupScheduler scheduler;

    @Test
    void cleanupExpiredImportBatches_shouldKeepCommittedBatchesAsRecoveryFact() {
        ReflectionTestUtils.setField(scheduler, "clock",
                Clock.fixed(Instant.parse("2026-04-10T10:00:00Z"), ZoneId.of("Asia/Shanghai")));
        ReflectionTestUtils.setField(scheduler, "batchLimit", 200);
        ReflectionTestUtils.setField(scheduler, "appendingTimeoutHours", 6);
        ReflectionTestUtils.setField(scheduler, "committedTempRetentionDays", 7);
        ReflectionTestUtils.setField(scheduler, "failedRetentionDays", 7);
        ReflectionTestUtils.setField(scheduler, "abortedRetentionDays", 1);

        LocalDateTime appendingCutoff = LocalDateTime.of(2026, 4, 10, 12, 0, 0);
        LocalDateTime bindingIdsCutoff = LocalDateTime.of(2026, 4, 10, 12, 0, 0);
        LocalDateTime committedCutoff = LocalDateTime.of(2026, 4, 3, 18, 0, 0);
        LocalDateTime failedCutoff = LocalDateTime.of(2026, 4, 3, 18, 0, 0);
        LocalDateTime abortedCutoff = LocalDateTime.of(2026, 4, 9, 18, 0, 0);
        when(questionImportBatchDOMapper.selectExpiredBatchIdsByStatusAndUpdatedBefore("APPENDING", appendingCutoff, 200))
                .thenReturn(List.of(9L, 10L));
        when(questionImportBatchDOMapper.selectExpiredBatchIdsByStatusAndUpdatedBefore("BINDING_IDS", bindingIdsCutoff, 200))
                .thenReturn(List.of(11L));
        when(questionImportBatchDOMapper.selectCommittedBatchIdsWithTempBefore(committedCutoff, 200))
                .thenReturn(List.of(1L, 2L));
        when(questionImportBatchDOMapper.selectExpiredBatchIdsByStatusAndUpdatedBefore("FAILED", failedCutoff, 200))
                .thenReturn(List.of(3L));
        when(questionImportBatchDOMapper.selectExpiredBatchIdsByStatusAndUpdatedBefore("ABORTED", abortedCutoff, 200))
                .thenReturn(List.of(4L));
        when(questionImportBatchDOMapper.markAbortedByIds(List.of(9L, 10L), "APPENDING", appendingCutoff,
                "import batch timed out before finish/commit")).thenReturn(2);
        when(questionImportBatchDOMapper.markFailedByIds(List.of(11L), "BINDING_IDS", bindingIdsCutoff,
                "import batch timed out while binding formal ids")).thenReturn(1);

        scheduler.cleanupExpiredImportBatches();

        verify(questionImportBatchDOMapper).selectExpiredBatchIdsByStatusAndUpdatedBefore("APPENDING", appendingCutoff, 200);
        verify(questionImportBatchDOMapper).selectExpiredBatchIdsByStatusAndUpdatedBefore("BINDING_IDS", bindingIdsCutoff, 200);
        verify(questionImportBatchDOMapper, never()).selectExpiredBatchIdsByStatusAndUpdatedBefore(eq("COMMITTED"), any(), any());
        verify(questionImportBatchDOMapper).selectCommittedBatchIdsWithTempBefore(committedCutoff, 200);
        verify(questionImportBatchDOMapper).selectExpiredBatchIdsByStatusAndUpdatedBefore("FAILED", failedCutoff, 200);
        verify(questionImportBatchDOMapper).selectExpiredBatchIdsByStatusAndUpdatedBefore("ABORTED", abortedCutoff, 200);
        verify(questionImportBatchDOMapper).markAbortedByIds(List.of(9L, 10L), "APPENDING", appendingCutoff,
                "import batch timed out before finish/commit");
        verify(questionImportBatchDOMapper).markFailedByIds(List.of(11L), "BINDING_IDS", bindingIdsCutoff,
                "import batch timed out while binding formal ids");

        InOrder inOrder = inOrder(questionImportTempDOMapper, questionImportBatchDOMapper);
        inOrder.verify(questionImportTempDOMapper).deleteByBatchIds(List.of(1L, 2L));
        inOrder.verify(questionImportBatchDOMapper, never()).deleteByIds(List.of(1L, 2L));
        inOrder.verify(questionImportTempDOMapper).deleteByBatchIds(List.of(3L));
        inOrder.verify(questionImportBatchDOMapper).deleteByIds(List.of(3L));
        inOrder.verify(questionImportTempDOMapper).deleteByBatchIds(List.of(4L));
        inOrder.verify(questionImportBatchDOMapper).deleteByIds(List.of(4L));
    }

    @Test
    void cleanupExpiredImportBatches_noExpiredBatches_shouldSkipDelete() {
        ReflectionTestUtils.setField(scheduler, "clock",
                Clock.fixed(Instant.parse("2026-04-10T10:00:00Z"), ZoneId.of("Asia/Shanghai")));
        ReflectionTestUtils.setField(scheduler, "batchLimit", 200);
        ReflectionTestUtils.setField(scheduler, "appendingTimeoutHours", 6);
        ReflectionTestUtils.setField(scheduler, "committedTempRetentionDays", 7);
        ReflectionTestUtils.setField(scheduler, "failedRetentionDays", 7);
        ReflectionTestUtils.setField(scheduler, "abortedRetentionDays", 1);

        when(questionImportBatchDOMapper.selectExpiredBatchIdsByStatusAndUpdatedBefore(eq("APPENDING"), any(LocalDateTime.class), eq(200)))
                .thenReturn(List.of());
        when(questionImportBatchDOMapper.selectExpiredBatchIdsByStatusAndUpdatedBefore(eq("BINDING_IDS"), any(LocalDateTime.class), eq(200)))
                .thenReturn(List.of());
        when(questionImportBatchDOMapper.selectCommittedBatchIdsWithTempBefore(any(LocalDateTime.class), eq(200)))
                .thenReturn(List.of());
        when(questionImportBatchDOMapper.selectExpiredBatchIdsByStatusAndUpdatedBefore(eq("FAILED"), any(LocalDateTime.class), eq(200)))
                .thenReturn(List.of());
        when(questionImportBatchDOMapper.selectExpiredBatchIdsByStatusAndUpdatedBefore(eq("ABORTED"), any(LocalDateTime.class), eq(200)))
                .thenReturn(List.of());

        scheduler.cleanupExpiredImportBatches();

        verify(questionImportBatchDOMapper, never()).markAbortedByIds(any(), any(), any(), any());
        verify(questionImportBatchDOMapper, never()).markFailedByIds(any(), any(), any(), any());
        verify(questionImportTempDOMapper, never()).deleteByBatchIds(any());
        verify(questionImportBatchDOMapper, never()).deleteByIds(any());
    }
}
