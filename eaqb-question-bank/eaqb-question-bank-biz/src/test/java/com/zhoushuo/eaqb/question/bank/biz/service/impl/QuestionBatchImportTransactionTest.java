package com.zhoushuo.eaqb.question.bank.biz.service.impl;

import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.rpc.DistributedIdGeneratorRpcService;
import com.zhoushuo.eaqb.question.bank.req.BatchImportQuestionRequestDTO;
import com.zhoushuo.eaqb.question.bank.req.QuestionDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collections;
import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QuestionBatchImportTransactionTest {
    private final EmbeddedDatabase database = new EmbeddedDatabaseBuilder()
            .generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
    private final JdbcTemplate jdbc = new JdbcTemplate(database);
    private final QuestionCrudAppService service = new QuestionCrudAppService();
    private final BatchImportQuestionRequestDTO request = new BatchImportQuestionRequestDTO();

    @BeforeEach
    void setUp() throws Exception {
        jdbc.execute("""
                create table t_question_bank (
                    id bigint primary key, created_by bigint, process_status varchar(32),
                    last_review_mode varchar(32), created_time timestamp, updated_time timestamp,
                    content clob, answer clob, analysis clob)
                """);
        SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
        factory.setDataSource(database);
        factory.setMapperLocations(new ClassPathResource("mapper/QuestionDOMapper.xml"));
        var mapper = new SqlSessionTemplate(factory.getObject()).getMapper(QuestionDOMapper.class);
        var access = mock(QuestionAccessSupport.class);
        when(access.requireCurrentUserId()).thenReturn(123L);
        var ids = mock(DistributedIdGeneratorRpcService.class);
        when(ids.nextQuestionBankEntityIds(1000)).thenAnswer(call -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            return LongStream.rangeClosed(1, 1000).boxed().toList();
        });
        when(ids.nextQuestionBankEntityIds(1)).thenAnswer(call -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            assertEquals(0, jdbc.queryForObject("select count(*) from t_question_bank where id <= 1000", Integer.class));
            return List.of(1001L);
        });
        ReflectionTestUtils.setField(service, "questionDOMapper", mapper);
        ReflectionTestUtils.setField(service, "questionAccessSupport", access);
        ReflectionTestUtils.setField(service, "distributedIdGeneratorRpcService", ids);
        ReflectionTestUtils.setField(service, "transactionTemplate",
                new TransactionTemplate(new DataSourceTransactionManager(database)));
        QuestionDTO question = new QuestionDTO();
        question.setContent("题目");
        request.setQuestions(Collections.nCopies(1001, question));
    }

    @AfterEach
    void close() {
        database.shutdown();
    }

    @Test
    void successfulBatchesCommitAllRows() {
        var result = service.batchImportQuestions(request).getData();

        assertTrue(result.isSuccess());
        assertEquals(1001, result.getSuccessCount());
        assertEquals(1001, jdbc.queryForObject("select count(*) from t_question_bank where created_by=123", Integer.class));
    }

    @Test
    void secondBatchConflictRollsBackTheFirstBatch() {
        jdbc.update("insert into t_question_bank (id, created_by) values (1001, 999)");

        var result = service.batchImportQuestions(request).getData();

        assertFalse(result.isSuccess());
        assertEquals(0, result.getSuccessCount());
        assertEquals(1001, result.getFailedCount());
        assertEquals("数据库约束冲突，请检查数据", result.getErrorMessage());
        assertEquals(List.of(999L), jdbc.queryForList("select created_by from t_question_bank", Long.class));
    }
}
