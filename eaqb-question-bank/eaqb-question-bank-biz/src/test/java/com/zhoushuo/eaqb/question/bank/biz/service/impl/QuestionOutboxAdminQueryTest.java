package com.zhoushuo.eaqb.question.bank.biz.service.impl;

import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionOutboxEventDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionProcessTaskDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.model.vo.FailedOutboxEventVO;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QuestionOutboxAdminQueryTest {

    @Test
    void defaultPage_shouldLimitRowsAndAvoidPerEventLookups() throws Exception {
        try (Fixture fixture = new Fixture()) {
            for (long id = 1; id <= 25; id++) {
                fixture.addEvent(id, "FAILED", true, true);
            }
            fixture.addEvent(99, "SENT", true, true);

            List<FailedOutboxEventVO> result = fixture.service.listFailedOutboxEvents().getData();

            assertEquals(20, result.size());
            assertEquals(LongStream.rangeClosed(1, 20).boxed().toList(),
                    result.stream().map(FailedOutboxEventVO::getEventId).toList());
            FailedOutboxEventVO first = result.get(0);
            assertEquals(1001L, first.getTaskId());
            assertEquals(2001L, first.getQuestionId());
            assertEquals("VALIDATE", first.getMode());
            assertEquals("FAILED", first.getTaskStatus());
            assertEquals("WAITING", first.getQuestionStatus());
            assertEquals("WAITING", first.getSourceQuestionStatus());
            assertEquals(8, first.getDispatchRetryCount());
            assertEquals("mq down", first.getLastError());
            assertNotNull(first.getLastErrorTime());
            verifyNoInteractions(fixture.tasks, fixture.questions);
        }
    }

    @Test
    void list_shouldRetainEventsWhoseTaskOrQuestionIsMissing() throws Exception {
        try (Fixture fixture = new Fixture()) {
            fixture.addEvent(1, "FAILED", true, true);
            fixture.addEvent(2, "FAILED", false, false);
            fixture.addEvent(3, "FAILED", true, false);

            List<FailedOutboxEventVO> result = fixture.service.listFailedOutboxEvents().getData();

            assertEquals(List.of(1L, 2L, 3L), result.stream().map(FailedOutboxEventVO::getEventId).toList());
            assertEquals(1002L, result.get(1).getTaskId());
            assertNull(result.get(1).getQuestionId());
            assertNull(result.get(1).getTaskStatus());
            assertEquals(2003L, result.get(2).getQuestionId());
            assertNull(result.get(2).getQuestionStatus());
        }
    }

    @Test
    void requestedPage_shouldReadOnlyItsRowsAndReturnEmptyBeyondLastPage() throws Exception {
        try (Fixture fixture = new Fixture()) {
            for (long id = 1; id <= 8; id++) {
                fixture.addEvent(id, "FAILED", true, true);
            }

            List<FailedOutboxEventVO> secondPage = fixture.service.listFailedOutboxEvents(2, 3).getData();
            List<FailedOutboxEventVO> lastPage = fixture.service.listFailedOutboxEvents(3, 3).getData();
            List<FailedOutboxEventVO> beyondLastPage = fixture.service.listFailedOutboxEvents(4, 3).getData();

            assertEquals(List.of(4L, 5L, 6L), secondPage.stream().map(FailedOutboxEventVO::getEventId).toList());
            assertEquals(List.of(7L, 8L), lastPage.stream().map(FailedOutboxEventVO::getEventId).toList());
            assertTrue(beyondLastPage.isEmpty());
            verifyNoInteractions(fixture.tasks, fixture.questions);
        }
    }

    private static final class Fixture implements AutoCloseable {
        private final SqlSession session;
        private final QuestionProcessTaskDOMapper tasks = mock(QuestionProcessTaskDOMapper.class);
        private final QuestionDOMapper questions = mock(QuestionDOMapper.class);
        private final QuestionOutboxAdminAppService service;

        private Fixture() throws Exception {
            UnpooledDataSource dataSource = new UnpooledDataSource("org.h2.Driver",
                    "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL", "sa", "");
            Configuration configuration = new Configuration(
                    new Environment("test", new JdbcTransactionFactory(), dataSource));
            String resource = "mapper/QuestionOutboxEventDOMapper.xml";
            try (InputStream xml = getClass().getClassLoader().getResourceAsStream(resource)) {
                new XMLMapperBuilder(xml, configuration, resource, configuration.getSqlFragments()).parse();
            }
            session = new SqlSessionFactoryBuilder().build(configuration).openSession(true);
            try (var statement = session.getConnection().createStatement()) {
                statement.execute("""
                        create table question_outbox_event (
                            id bigint primary key, task_id bigint, event_status varchar(32),
                            dispatch_retry_count int, next_retry_time timestamp, last_error clob,
                            last_error_time timestamp, created_time timestamp, updated_time timestamp
                        )
                        """);
                statement.execute("""
                        create table question_process_task (
                            id bigint primary key, question_id bigint, mode varchar(32),
                            task_status varchar(32), source_question_status varchar(32)
                        )
                        """);
                // No text columns: this list needs only the question's identity and state.
                statement.execute("create table t_question_bank (id bigint primary key, process_status varchar(32))");
            }
            service = new QuestionOutboxAdminAppService(session.getMapper(QuestionOutboxEventDOMapper.class),
                    tasks, questions, mock(QuestionOutboxAdminRetryLogWriter.class));
        }

        private void addEvent(long id, String status, boolean hasTask, boolean hasQuestion) throws SQLException {
            try (var statement = session.getConnection().createStatement()) {
                statement.executeUpdate("insert into question_outbox_event values (" + id + ", " + (1000 + id)
                        + ", '" + status + "', 8, null, 'mq down', '2026-12-01 10:00:00',"
                        + " '2026-12-01 09:00:00', '2026-12-01 10:00:00')");
                if (hasTask) {
                    statement.executeUpdate("insert into question_process_task values (" + (1000 + id) + ", "
                            + (2000 + id) + ", 'VALIDATE', 'FAILED', 'WAITING')");
                }
                if (hasQuestion) {
                    statement.executeUpdate("insert into t_question_bank values (" + (2000 + id) + ", 'WAITING')");
                }
            }
        }

        @Override
        public void close() {
            session.close();
        }
    }
}
