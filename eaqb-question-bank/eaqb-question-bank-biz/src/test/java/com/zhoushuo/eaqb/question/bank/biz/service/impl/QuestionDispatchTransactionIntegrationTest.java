package com.zhoushuo.eaqb.question.bank.biz.service.impl;

import com.zhoushuo.eaqb.distributed.id.generator.api.DistributedIdGeneratorFeignApi;
import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionOutboxEventDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionProcessTaskDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionValidationRecordDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.enums.ResponseCodeEnum;
import com.zhoushuo.eaqb.question.bank.biz.rpc.DistributedIdGeneratorRpcService;
import com.zhoushuo.framework.biz.context.holder.LoginUserContextHolder;
import com.zhoushuo.framework.common.exception.BizException;
import jakarta.annotation.Resource;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringJUnitConfig(QuestionDispatchTransactionIntegrationTest.TestConfig.class)
class QuestionDispatchTransactionIntegrationTest {

    @Resource
    private QuestionDispatchAppService questionDispatchAppService;

    @Resource
    private DistributedIdGeneratorFeignApi distributedIdGeneratorFeignApi;

    @Resource
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void clearUserContext() {
        LoginUserContextHolder.remove();
    }

    @Test
    void outboxInsertFailure_shouldRollbackOnlyTheFailingQuestionAndTask() {
        jdbcTemplate.update("""
                insert into t_question_bank (id, created_by, process_status)
                values (1, 123, 'WAITING'), (2, 123, 'WAITING')
                """);
        jdbcTemplate.update("insert into question_outbox_event (id, task_id, event_status) values (9002, 9902, 'SENT')");
        when(distributedIdGeneratorFeignApi.getSegmentIds("leaf-segment-questionbank-id", 4)).thenAnswer(call -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            return List.of("8001", "9001", "8002", "9002");
        });
        LoginUserContextHolder.setUserId(123L);

        BizException failure = assertThrows(BizException.class,
                () -> questionDispatchAppService.sendQuestionsToQueue(List.of(1L, 2L), "GENERATE"));

        assertEquals(ResponseCodeEnum.QUESTION_SEND_FAILED.getErrorCode(), failure.getErrorCode());
        assertEquals(1, jdbcTemplate.queryForObject(
                "select count(*) from t_question_bank where process_status = 'WAITING'", Integer.class));
        assertEquals(List.of(8001L), jdbcTemplate.queryForList("select id from question_process_task", Long.class));
        assertEquals("DISPATCHING", jdbcTemplate.queryForObject("""
                select q.process_status from t_question_bank q
                join question_process_task t on t.question_id = q.id
                join question_outbox_event e on e.task_id = t.id
                where e.id = 9001 and e.event_status = 'NEW' and t.task_status = 'PENDING_DISPATCH'
                """, String.class));
        assertEquals(9902L, jdbcTemplate.queryForObject(
                "select task_id from question_outbox_event where id = 9002", Long.class));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @Import({QuestionDispatchAppService.class, QuestionDispatchServiceImpl.class,
            QuestionAccessSupport.class, DistributedIdGeneratorRpcService.class})
    static class TestConfig {

        @Bean(destroyMethod = "shutdown")
        EmbeddedDatabase dataSource() {
            return new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
        }

        @Bean
        DataSourceTransactionManager transactionManager(DataSource dataSource) {
            return new DataSourceTransactionManager(dataSource);
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource dataSource) {
            JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
            jdbcTemplate.execute("""
                    create table t_question_bank (
                        id bigint primary key, created_by bigint, process_status varchar(32),
                        last_review_mode varchar(32), created_time timestamp, updated_time timestamp,
                        content clob, answer clob, analysis clob
                    )
                    """);
            jdbcTemplate.execute("""
                    create table question_process_task (
                        id bigint primary key, question_id bigint, mode varchar(32), attempt_no int,
                        task_status varchar(32), callback_key varchar(64), source_question_status varchar(32),
                        failure_reason clob, created_time timestamp, updated_time timestamp
                    )
                    """);
            jdbcTemplate.execute("""
                    create table question_outbox_event (
                        id bigint primary key, task_id bigint, event_status varchar(32), dispatch_retry_count int,
                        next_retry_time timestamp, last_error clob, last_error_time timestamp,
                        created_time timestamp, updated_time timestamp
                    )
                    """);
            return jdbcTemplate;
        }

        @Bean
        SqlSessionTemplate sqlSessionTemplate(DataSource dataSource) throws Exception {
            SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
            factory.setDataSource(dataSource);
            factory.setMapperLocations(new ClassPathResource("mapper/QuestionDOMapper.xml"),
                    new ClassPathResource("mapper/QuestionProcessTaskDOMapper.xml"),
                    new ClassPathResource("mapper/QuestionOutboxEventDOMapper.xml"));
            return new SqlSessionTemplate(factory.getObject());
        }

        @Bean
        QuestionDOMapper questionDOMapper(SqlSessionTemplate template) {
            return template.getMapper(QuestionDOMapper.class);
        }

        @Bean
        QuestionProcessTaskDOMapper questionProcessTaskDOMapper(SqlSessionTemplate template) {
            return template.getMapper(QuestionProcessTaskDOMapper.class);
        }

        @Bean
        QuestionOutboxEventDOMapper questionOutboxEventDOMapper(SqlSessionTemplate template) {
            return template.getMapper(QuestionOutboxEventDOMapper.class);
        }

        @Bean
        QuestionValidationRecordDOMapper questionValidationRecordDOMapper() {
            return mock(QuestionValidationRecordDOMapper.class);
        }

        @Bean
        DistributedIdGeneratorFeignApi distributedIdGeneratorFeignApi() {
            return mock(DistributedIdGeneratorFeignApi.class);
        }

        @Bean
        RocketMQTemplate rocketMQTemplate() {
            return mock(RocketMQTemplate.class);
        }
    }
}
