package com.zhoushuo.eaqb.question.bank.biz.domain.mapper;

import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInterceptor;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

class QuestionPageOrderMapperTest {
    @Test
    void selectByExample_shouldOrderByUpdatedTimeThenDescendingIdAcrossPages() throws Exception {
        UnpooledDataSource dataSource = new UnpooledDataSource("org.h2.Driver",
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL", "sa", "");
        Configuration configuration = new Configuration(
                new Environment("test", new JdbcTransactionFactory(), dataSource));
        configuration.setMapUnderscoreToCamelCase(true);
        PageInterceptor pageInterceptor = new PageInterceptor();
        Properties properties = new Properties();
        properties.setProperty("helperDialect", "mysql");
        pageInterceptor.setProperties(properties);
        configuration.addInterceptor(pageInterceptor);
        String resource = "mapper/QuestionDOMapper.xml";
        try (InputStream xml = getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(xml, configuration, resource, configuration.getSqlFragments()).parse();
        }

        try (SqlSession session = new SqlSessionFactoryBuilder().build(configuration).openSession(true)) {
            try (var statement = session.getConnection().createStatement()) {
                statement.execute("""
                        create table t_question_bank (
                            id bigint primary key, created_by bigint not null,
                            process_status varchar(32), updated_time timestamp not null,
                            content clob, answer clob, analysis clob
                        )
                        """);
                statement.execute("""
                        insert into t_question_bank (id, created_by, process_status, updated_time) values
                            (1, 123, 'WAITING', timestamp '2026-12-06 12:00:00'),
                            (2, 123, 'WAITING', timestamp '2026-12-06 11:00:00'),
                            (3, 123, 'WAITING', timestamp '2026-12-06 11:00:00'),
                            (4, 123, 'WAITING', timestamp '2026-12-06 11:00:00'),
                            (5, 123, 'WAITING', timestamp '2026-12-06 11:00:00'),
                            (6, 123, 'WAITING', timestamp '2026-12-06 11:00:00'),
                            (7, 123, 'WAITING', timestamp '2026-12-06 11:00:00'),
                            (100, 123, 'WAITING', timestamp '2026-12-06 10:00:00'),
                            (200, 456, 'WAITING', timestamp '2026-12-06 13:00:00')
                        """);
            }
            QuestionDOMapper mapper = session.getMapper(QuestionDOMapper.class);
            QuestionDO query = new QuestionDO();
            query.setCreatedBy(123L);

            List<Long> firstPage;
            try (Page<QuestionDO> page = PageHelper.startPage(1, 4)) {
                firstPage = mapper.selectByExample(query).stream().map(QuestionDO::getId).toList();
                assertEquals(8L, page.getTotal());
            }
            List<Long> secondPage;
            try (Page<QuestionDO> page = PageHelper.startPage(2, 4)) {
                secondPage = mapper.selectByExample(query).stream().map(QuestionDO::getId).toList();
                assertEquals(8L, page.getTotal());
            }

            List<Long> combined = new ArrayList<>(firstPage);
            combined.addAll(secondPage);
            assertAll(
                    () -> assertEquals(List.of(1L, 7L, 6L, 5L), firstPage),
                    () -> assertEquals(List.of(4L, 3L, 2L, 100L), secondPage),
                    () -> assertEquals(8, combined.size()),
                    () -> assertEquals(8, new HashSet<>(combined).size(), "pages must not repeat a question"),
                    () -> assertEquals(Set.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 100L), new HashSet<>(combined))
            );
        }
    }
}
