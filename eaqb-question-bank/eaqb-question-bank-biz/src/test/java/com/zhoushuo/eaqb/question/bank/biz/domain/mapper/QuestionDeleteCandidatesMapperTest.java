package com.zhoushuo.eaqb.question.bank.biz.domain.mapper;

import com.zhoushuo.eaqb.question.bank.biz.domain.dataobject.QuestionDO;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class QuestionDeleteCandidatesMapperTest {
    @Test
    void selectDeleteCandidates_shouldFilterRequestedIdsAndOwnerWithoutLoadingContent() throws Exception {
        UnpooledDataSource dataSource = new UnpooledDataSource("org.h2.Driver",
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL", "sa", "");
        Configuration configuration = new Configuration(
                new Environment("test", new JdbcTransactionFactory(), dataSource));
        String resource = "mapper/QuestionDOMapper.xml";
        try (InputStream xml = getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(xml, configuration, resource, configuration.getSqlFragments()).parse();
        }

        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(true)) {
            try (var statement = session.getConnection().createStatement()) {
                statement.execute("""
                        create table t_question_bank (
                            id bigint primary key, created_by bigint not null,
                            process_status varchar(32), content clob
                        )
                        """);
                statement.execute("""
                        insert into t_question_bank values
                            (1, 123, 'WAITING', 'requested question'),
                            (2, 456, 'WAITING', 'another user'),
                            (3, 123, 'WAITING', 'not requested'),
                            (4, 123, 'COMPLETED', 'not mutable')
                        """);
            }
            QuestionDOMapper mapper = session.getMapper(QuestionDOMapper.class);
            List<QuestionDO> candidates = mapper.selectDeleteCandidates(List.of(1L, 2L, 4L, 1L, 999L), 123L);

            assertEquals(List.of(1L, 4L), candidates.stream().map(QuestionDO::getId).sorted().toList());
            assertEquals("WAITING", candidates.stream().filter(row -> row.getId() == 1L).findFirst().orElseThrow().getProcessStatus());
            for (QuestionDO candidate : candidates) {
                assertNull(candidate.getContent());
            }

            // 查询后状态发生变化，删除语句仍要按当前归属和状态过滤。
            try (var statement = session.getConnection().createStatement()) {
                statement.executeUpdate("update t_question_bank set process_status = 'PROCESSING' where id = 1");
            }
            assertEquals(0, mapper.deleteBatchByCreatorAndStatuses(List.of(1L, 2L, 4L), 123L,
                    List.of("WAITING", "PROCESS_FAILED")));
        }
    }
}
