package com.zhoushuo.eaqb.user.biz.service.impl;

import com.zhoushuo.eaqb.user.biz.domain.mapper.UserDOMapper;
import com.zhoushuo.eaqb.user.biz.rpc.DistributedIdGeneratorRpcService;
import com.zhoushuo.eaqb.user.biz.rpc.OssRpcService;
import com.zhoushuo.eaqb.user.biz.service.UserService;
import com.zhoushuo.eaqb.user.dto.req.RegisterUserReqDTO;
import com.zhoushuo.framework.common.exception.BizException;
import jakarta.annotation.Resource;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringJUnitConfig(UserRegistrationTransactionTest.TestConfig.class)
class UserRegistrationTransactionTest {

    @Resource
    private UserService userService;
    @Resource
    private DataSource dataSource;
    @Resource
    private DataSourceTransactionManager transactionManager;
    @MockBean
    private DistributedIdGeneratorRpcService ids;
    @MockBean
    private RedisTemplate<String, Object> redisTemplate;
    @MockBean
    private ValueOperations<String, Object> roles;
    @MockBean
    private OssRpcService ossRpcService;
    @MockBean
    private PasswordEncoder passwordEncoder;

    private JdbcTemplate jdbc;
    private final RegisterUserReqDTO request = new RegisterUserReqDTO();

    @BeforeEach
    void setUp() {
        request.setPhone("13800138000");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("set mode MySQL");
        jdbc.execute("drop all objects");
        jdbc.execute("""
                create table t_user (
                    id bigint primary key, phone varchar(20) unique, eaqb_id varchar(32), password varchar(128),
                    nickname varchar(64), avatar_object_key varchar(255), birthday date,
                    background_img_object_key varchar(255), sex int, status int, introduction varchar(100),
                    create_time timestamp, update_time timestamp, is_deleted int default 0)
                """);
        jdbc.execute("""
                create table t_user_role_rel (
                    id bigint auto_increment primary key, user_id bigint, role_id bigint,
                    create_time timestamp, update_time timestamp, is_deleted int default 0,
                    unique (user_id, role_id))
                """);
        jdbc.execute("""
                create table t_role (
                    id bigint primary key, role_key varchar(32), role_name varchar(32), status int default 0,
                    sort int, remark varchar(64), create_time timestamp, update_time timestamp, is_deleted int default 0)
                """);
        jdbc.update("insert into t_role(id,role_key) values (1,'common_user'), (2,'admin')");
        when(ids.getEaqbId()).thenReturn("10001");
        when(ids.getUserId()).thenReturn("101");
    }

    @Test
    void roleDuplicateRollsBackUserInsteadOfReturningItsUncommittedId() {
        jdbc.update("insert into t_user_role_rel(user_id,role_id) values (101,1)");

        assertThrows(DuplicateKeyException.class, () -> userService.register(request));

        assertEquals(0, jdbc.queryForObject("select count(*) from t_user", Integer.class));
        verifyNoInteractions(redisTemplate);
    }

    @Test
    void disabledDefaultRoleRollsBackBothInserts() {
        jdbc.update("update t_role set status = 1 where id = 1");

        assertThrows(IllegalStateException.class, () -> userService.register(request));

        assertEquals(0, jdbc.queryForObject("select count(*) from t_user", Integer.class));
        assertEquals(0, jdbc.queryForObject("select count(*) from t_user_role_rel", Integer.class));
        verifyNoInteractions(redisTemplate);
    }

    @Test
    void competingRegistrationReusesCommittedUserAndRestoresTheirActualRoles() {
        when(ids.getUserId()).thenAnswer(call -> {
            TransactionTemplate other = new TransactionTemplate(transactionManager);
            other.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            other.executeWithoutResult(status -> {
                jdbc.update("insert into t_user(id,phone) values (202,?)", request.getPhone());
                jdbc.update("insert into t_role(id, role_key, status, is_deleted) values (3, 'disabled', 1, 0), (4, 'deleted', 0, 1)");
                jdbc.update("""
                        insert into t_user_role_rel(user_id,role_id,is_deleted)
                        values (202,2,0), (202,1,1), (202,3,0), (202,4,0)
                        """);
            });
            return "101";
        });
        when(redisTemplate.opsForValue()).thenReturn(roles);

        assertEquals(202L, userService.register(request).getData());

        assertEquals(1, jdbc.queryForObject("select count(*) from t_user", Integer.class));
        verify(roles).setIfAbsent("user:roles:202", "[\"admin\"]");
    }

    @Test
    void retryAfterRedisFailureRepairsCacheWithoutAllocatingAnotherId() {
        when(redisTemplate.opsForValue()).thenReturn(roles);
        RedisConnectionFailureException unavailable = new RedisConnectionFailureException("Redis unavailable");
        doAnswer(call -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            throw unavailable;
        }).when(roles).set("user:roles:101", "[\"common_user\"]");

        assertSame(unavailable, assertThrows(RedisConnectionFailureException.class, () -> userService.register(request)));

        assertEquals(1, jdbc.queryForObject("select count(*) from t_user", Integer.class));
        assertEquals(1, jdbc.queryForObject("select count(*) from t_user_role_rel", Integer.class));
        assertEquals(101L, userService.register(request).getData());
        verify(roles).setIfAbsent("user:roles:101", "[\"common_user\"]");
        verify(ids, times(1)).getUserId();
    }

    @Test
    void idServiceFailurePropagatesBeforeOpeningDatabaseTransaction() {
        BizException failure = new BizException("ID-123", "ID 服务不可用");
        when(ids.getUserId()).thenAnswer(call -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            throw failure;
        });

        assertSame(failure, assertThrows(BizException.class, () -> userService.register(request)));

        assertEquals(0, jdbc.queryForObject("select count(*) from t_user", Integer.class));
        verifyNoInteractions(redisTemplate);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    @MapperScan(basePackageClasses = UserDOMapper.class)
    @Import(UserServiceImpl.class)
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
        TransactionTemplate transactionTemplate(DataSourceTransactionManager manager) {
            return new TransactionTemplate(manager);
        }

        @Bean
        SqlSessionFactory sqlSessionFactory(DataSource dataSource) throws Exception {
            SqlSessionFactoryBean factory = new SqlSessionFactoryBean();
            factory.setDataSource(dataSource);
            factory.setMapperLocations(new PathMatchingResourcePatternResolver()
                    .getResources("classpath:/mapper/*DOMapper.xml"));
            return factory.getObject();
        }
    }
}
