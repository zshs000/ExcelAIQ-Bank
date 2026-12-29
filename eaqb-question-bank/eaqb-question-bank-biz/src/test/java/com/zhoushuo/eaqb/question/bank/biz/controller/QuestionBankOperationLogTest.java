package com.zhoushuo.eaqb.question.bank.biz.controller;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.zhoushuo.eaqb.question.bank.biz.service.QuestionService;
import com.zhoushuo.eaqb.question.bank.req.AppendImportChunkRequestDTO;
import com.zhoushuo.eaqb.question.bank.req.BatchImportQuestionRequestDTO;
import com.zhoushuo.eaqb.question.bank.req.ImportQuestionRowDTO;
import com.zhoushuo.eaqb.question.bank.req.QuestionDTO;
import com.zhoushuo.eaqb.question.bank.resp.AppendImportChunkResponseDTO;
import com.zhoushuo.eaqb.question.bank.resp.BatchImportQuestionResponseDTO;
import com.zhoushuo.framework.biz.operationlog.aspect.ApiOperationLogAspect;
import com.zhoushuo.framework.common.response.Response;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuestionBankOperationLogTest {
    @Test
    void importLogsShouldKeepMetadataAndOmitQuestionContent() {
        QuestionService service = mock(QuestionService.class);
        QuestionBankController target = new QuestionBankController();
        ReflectionTestUtils.setField(target, "questionService", service);
        AspectJProxyFactory factory = new AspectJProxyFactory(target);
        factory.addAspect(new ApiOperationLogAspect());
        QuestionBankController controller = factory.getProxy();

        BatchImportQuestionRequestDTO batch = new BatchImportQuestionRequestDTO();
        QuestionDTO question = new QuestionDTO();
        question.setContent("legacy-import-question");
        batch.setQuestions(List.of(question));
        Response<BatchImportQuestionResponseDTO> batchResult =
                Response.success(BatchImportQuestionResponseDTO.builder().totalCount(1).build());
        when(service.batchImportQuestions(batch)).thenReturn(batchResult);

        AppendImportChunkRequestDTO chunk = new AppendImportChunkRequestDTO();
        chunk.setBatchId(101L);
        chunk.setChunkNo(2);
        chunk.setRowCount(1);
        ImportQuestionRowDTO row = new ImportQuestionRowDTO();
        row.setContent("chunk-import-question");
        chunk.setRows(List.of(row));
        Response<AppendImportChunkResponseDTO> chunkResult =
                Response.success(AppendImportChunkResponseDTO.builder().batchId(101L).build());
        when(service.appendImportChunk(chunk)).thenReturn(chunkResult);

        Logger logger = (Logger) LoggerFactory.getLogger(ApiOperationLogAspect.class);
        Logger controllerLogger = (Logger) LoggerFactory.getLogger(QuestionBankController.class);
        Level previousLevel = logger.getLevel();
        Level previousControllerLevel = controllerLogger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        controllerLogger.addAppender(appender);
        logger.setLevel(Level.INFO);
        controllerLogger.setLevel(Level.INFO);
        try {
            assertSame(batchResult, controller.batchImportQuestions(batch));
            assertSame(chunkResult, controller.appendImportChunk(chunk));
            List<String> messages = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertTrue(messages.stream().anyMatch(log -> log.contains("批量导入题目") && log.contains("totalCount")));
            assertTrue(messages.stream().anyMatch(log -> log.contains("batchId=101, chunkNo=2, rowCount=1")));
            assertFalse(messages.stream().anyMatch(log -> log.contains("legacy-import-question")));
            assertFalse(messages.stream().anyMatch(log -> log.contains("chunk-import-question")));
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
            controllerLogger.detachAppender(appender);
            controllerLogger.setLevel(previousControllerLevel);
            appender.stop();
        }
    }
}
