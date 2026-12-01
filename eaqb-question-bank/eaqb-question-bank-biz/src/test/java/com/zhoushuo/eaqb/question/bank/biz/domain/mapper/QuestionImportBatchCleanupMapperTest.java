package com.zhoushuo.eaqb.question.bank.biz.domain.mapper;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.InputStream;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QuestionImportBatchCleanupMapperTest {
    private static final LocalDateTime CUTOFF = LocalDateTime.of(2026, 12, 1, 10, 0);
    private static final String NAMESPACE = QuestionImportBatchDOMapper.class.getName();

    @ParameterizedTest
    @CsvSource({"APPENDING,markAbortedByIds,ABORTED", "BINDING_IDS,markFailedByIds,FAILED"})
    void cleanup_shouldRecheckTimeoutAfterScanning(String status, String updateMethod, String terminalStatus)
            throws Exception {
        UnpooledDataSource dataSource = new UnpooledDataSource("org.h2.Driver",
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL", "sa", "");
        Configuration configuration = new Configuration(
                new Environment("test", new JdbcTransactionFactory(), dataSource));
        String resource = "mapper/QuestionImportBatchDOMapper.xml";
        try (InputStream xml = getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(xml, configuration, resource, configuration.getSqlFragments()).parse();
        }

        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(true)) {
            Connection connection = session.getConnection();
            try (var statement = connection.createStatement()) {
                statement.execute("""
                        create table t_question_import_batch (
                            id bigint primary key,
                            status varchar(32) not null,
                            updated_time timestamp not null,
                            error_message varchar(512)
                        )
                        """);
            }
            insertBatch(connection, 1L, status, CUTOFF.minusMinutes(10));
            insertBatch(connection, 2L, status, CUTOFF.minusMinutes(9));
            insertBatch(connection, 3L, status, CUTOFF);
            insertBatch(connection, 4L, status, CUTOFF.minusMinutes(8));
            insertBatch(connection, 5L, status, CUTOFF.minusMinutes(7));

            QuestionImportBatchDOMapper mapper = session.getMapper(QuestionImportBatchDOMapper.class);
            List<Long> candidates = mapper.selectExpiredBatchIdsByStatusAndUpdatedBefore(status, CUTOFF, 3);
            assertEquals(List.of(1L, 2L, 4L), candidates);

            // 扫描完成后，另一个请求刷新了 2 号批次，并将 4 号批次推进到 READY。
            try (var update = connection.prepareStatement(
                    "update t_question_import_batch set updated_time = ? where id = 2")) {
                update.setObject(1, CUTOFF.plusSeconds(1));
                update.executeUpdate();
            }
            try (var update = connection.createStatement()) {
                update.executeUpdate("update t_question_import_batch set status = 'READY' where id = 4");
            }

            int affected = session.update(NAMESPACE + "." + updateMethod, Map.of(
                    "ids", candidates, "expectedStatus", status,
                    "updatedBefore", CUTOFF, "errorMessage", "timed out"));

            assertEquals(1, affected, "只有仍然超时且状态未变的候选批次可被终止");
            assertEquals(terminalStatus, statusOf(connection, 1L));
            assertEquals(status, statusOf(connection, 2L));
            assertEquals(status, statusOf(connection, 3L));
            assertEquals("READY", statusOf(connection, 4L));
            assertEquals(status, statusOf(connection, 5L));
        }
    }

    private void insertBatch(Connection connection, long id, String status, LocalDateTime updatedTime)
            throws Exception {
        try (PreparedStatement insert = connection.prepareStatement(
                "insert into t_question_import_batch (id, status, updated_time) values (?, ?, ?)")) {
            insert.setLong(1, id);
            insert.setString(2, status);
            insert.setObject(3, updatedTime);
            insert.executeUpdate();
        }
    }

    private String statusOf(Connection connection, long id) throws Exception {
        try (PreparedStatement select = connection.prepareStatement(
                "select status from t_question_import_batch where id = ?")) {
            select.setLong(1, id);
            try (ResultSet result = select.executeQuery()) {
                result.next();
                return result.getString(1);
            }
        }
    }
}
