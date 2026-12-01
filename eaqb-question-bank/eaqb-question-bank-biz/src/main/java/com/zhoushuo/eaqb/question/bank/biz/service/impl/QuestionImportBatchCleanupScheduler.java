package com.zhoushuo.eaqb.question.bank.biz.service.impl;

import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionImportBatchDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionImportTempDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.enums.QuestionImportBatchStatusEnum;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

@Slf4j
@Component
public class QuestionImportBatchCleanupScheduler {

    private static final String APPENDING_TIMEOUT_MESSAGE = "import batch timed out before finish/commit";
    private static final String BINDING_IDS_TIMEOUT_MESSAGE = "import batch timed out while binding formal ids";

    private final QuestionImportBatchDOMapper questionImportBatchDOMapper;
    private final QuestionImportTempDOMapper questionImportTempDOMapper;
    private Clock clock = Clock.systemDefaultZone();

    @Value("${question.import.cleanup.batch-limit:200}")
    private int batchLimit = 200;

    @Value("${question.import.cleanup.appending-timeout-hours:6}")
    private int appendingTimeoutHours = 6;

    @Value("${question.import.cleanup.committed-temp-retention-days:7}")
    private int committedTempRetentionDays = 7;

    @Value("${question.import.cleanup.failed-retention-days:7}")
    private int failedRetentionDays = 7;

    @Value("${question.import.cleanup.aborted-retention-days:1}")
    private int abortedRetentionDays = 1;

    public QuestionImportBatchCleanupScheduler(QuestionImportBatchDOMapper questionImportBatchDOMapper,
                                               QuestionImportTempDOMapper questionImportTempDOMapper) {
        this.questionImportBatchDOMapper = questionImportBatchDOMapper;
        this.questionImportTempDOMapper = questionImportTempDOMapper;
    }

    @Scheduled(
            initialDelayString = "${question.import.cleanup.initial-delay-ms:60000}",
            fixedDelayString = "${question.import.cleanup.delay-ms:3600000}"
    )
    public void cleanupExpiredImportBatches() {
        abortTimedOutAppendingBatches();
        failTimedOutBindingIdsBatches();
        cleanupCommittedTempRows();
        cleanupStatus(QuestionImportBatchStatusEnum.FAILED.getCode(), failedRetentionDays);
        cleanupStatus(QuestionImportBatchStatusEnum.ABORTED.getCode(), abortedRetentionDays);
    }

    private void abortTimedOutAppendingBatches() {
        try {
            LocalDateTime updatedBefore = LocalDateTime.now(clock).minusHours(appendingTimeoutHours);
            List<Long> timedOutBatchIds = defaultIfNull(
                    questionImportBatchDOMapper.selectExpiredBatchIdsByStatusAndUpdatedBefore(
                            QuestionImportBatchStatusEnum.APPENDING.getCode(), updatedBefore, batchLimit)
            );
            if (timedOutBatchIds.isEmpty()) {
                return;
            }
            int abortedCount = questionImportBatchDOMapper.markAbortedByIds(
                    timedOutBatchIds,
                    QuestionImportBatchStatusEnum.APPENDING.getCode(),
                    updatedBefore,
                    APPENDING_TIMEOUT_MESSAGE
            );
            log.info("中止超时导入批次完成, count={}", abortedCount);
        } catch (Exception e) {
            log.error("中止超时导入批次异常", e);
        }
    }

    private void failTimedOutBindingIdsBatches() {
        try {
            // BINDING_IDS 有意复用 APPENDING 超时时间：绑定阶段长时间停留同样说明本次导入已不再推进。
            // 后续如果运维上需要给 formal_id 绑定阶段单独设置恢复窗口，再拆独立配置项。
            LocalDateTime updatedBefore = LocalDateTime.now(clock).minusHours(appendingTimeoutHours);
            List<Long> timedOutBatchIds = defaultIfNull(
                    questionImportBatchDOMapper.selectExpiredBatchIdsByStatusAndUpdatedBefore(
                            QuestionImportBatchStatusEnum.BINDING_IDS.getCode(), updatedBefore, batchLimit)
            );
            if (timedOutBatchIds.isEmpty()) {
                return;
            }
            int failedCount = questionImportBatchDOMapper.markFailedByIds(
                    timedOutBatchIds,
                    QuestionImportBatchStatusEnum.BINDING_IDS.getCode(),
                    updatedBefore,
                    BINDING_IDS_TIMEOUT_MESSAGE
            );
            log.info("标记超时 formal_id 绑定批次失败完成, count={}", failedCount);
        } catch (Exception e) {
            log.error("标记超时 formal_id 绑定批次失败异常", e);
        }
    }

    private void cleanupCommittedTempRows() {
        try {
            LocalDateTime updatedBefore = LocalDateTime.now(clock).minusDays(committedTempRetentionDays);
            List<Long> committedBatchIds = defaultIfNull(
                    questionImportBatchDOMapper.selectCommittedBatchIdsWithTempBefore(updatedBefore, batchLimit)
            );
            if (committedBatchIds.isEmpty()) {
                return;
            }

            questionImportTempDOMapper.deleteByBatchIds(committedBatchIds);
            log.info("清理已提交导入批次临时明细完成, count={}", committedBatchIds.size());
        } catch (Exception e) {
            log.error("清理已提交导入批次临时明细异常", e);
        }
    }

    private void cleanupStatus(String status, int retentionDays) {
        try {
            LocalDateTime updatedBefore = LocalDateTime.now(clock).minusDays(retentionDays);
            List<Long> expiredBatchIds = defaultIfNull(
                    questionImportBatchDOMapper.selectExpiredBatchIdsByStatusAndUpdatedBefore(status, updatedBefore, batchLimit)
            );
            if (expiredBatchIds.isEmpty()) {
                return;
            }

            questionImportTempDOMapper.deleteByBatchIds(expiredBatchIds);
            questionImportBatchDOMapper.deleteByIds(expiredBatchIds);
            log.info("清理过期导入批次完成, status={}, count={}", status, expiredBatchIds.size());
        } catch (Exception e) {
            log.error("清理过期导入批次异常, status={}", status, e);
            // TODO: when multiple instances of question-bank are deployed, protect this cleanup scanner
            // with a distributed lock or row-claiming strategy to avoid duplicate concurrent cleanup.
        }
    }

    private List<Long> defaultIfNull(List<Long> ids) {
        return ids == null ? Collections.emptyList() : ids;
    }
}
