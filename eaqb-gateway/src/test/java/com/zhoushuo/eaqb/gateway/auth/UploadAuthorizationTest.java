package com.zhoushuo.eaqb.gateway.auth;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.context.SaTokenContext;
import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.reactor.context.SaReactorSyncHolder;
import cn.dev33.satoken.reactor.filter.SaReactorFilter;
import cn.dev33.satoken.reactor.spring.SaTokenContextForSpringReactor;
import cn.dev33.satoken.stp.StpInterface;
import cn.dev33.satoken.stp.StpLogic;
import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UploadAuthorizationTest {

    private final AtomicInteger roleQueries = new AtomicInteger();
    private final AtomicBoolean forwarded = new AtomicBoolean();
    private List<String> roles;
    private StpLogic previousLogic;
    private StpInterface previousInterface;
    private SaTokenContext previousContext;
    private Logger configurationLogger;
    private Level previousLevel;

    @BeforeEach
    void setUp() {
        previousLogic = StpUtil.getStpLogic();
        previousInterface = SaManager.getStpInterface();
        previousContext = SaManager.getSaTokenContext();
        SaManager.setSaTokenContext(new SaTokenContextForSpringReactor());
        StpUtil.setStpLogic(new StpLogic("login") {
            @Override
            public Object getLoginId() {
                return 1001L;
            }
        });
        SaManager.setStpInterface(new StpInterface() {
            @Override
            public List<String> getPermissionList(Object loginId, String loginType) {
                return List.of();
            }

            @Override
            public List<String> getRoleList(Object loginId, String loginType) {
                roleQueries.incrementAndGet();
                return roles;
            }
        });
        configurationLogger = (Logger) LoggerFactory.getLogger(SaTokenConfigure.class);
        previousLevel = configurationLogger.getLevel();
        configurationLogger.setLevel(Level.INFO);
    }

    @AfterEach
    void tearDown() {
        SaReactorSyncHolder.clearContext();
        StpUtil.setStpLogic(previousLogic);
        SaManager.setStpInterface(previousInterface);
        SaManager.setSaTokenContext(previousContext);
        configurationLogger.setLevel(previousLevel);
    }

    @Test
    void upload_commonUserShouldBeAllowedWithOneRoleLookupWhenDebugIsDisabled() {
        roles = List.of("common_user");

        invokeUploadFilter();

        assertAll(
                () -> assertFalse(configurationLogger.isDebugEnabled()),
                () -> assertTrue(forwarded.get(), "普通用户应继续通过上传鉴权"),
                () -> assertEquals(1, roleQueries.get(), "DEBUG 关闭时上传鉴权仍重复读取角色")
        );
    }

    @Test
    void upload_otherRoleShouldBeDeniedWithOneRoleLookup() {
        roles = List.of("other_role");

        assertThrows(NotPermissionException.class, this::invokeUploadFilter);

        assertAll(
                () -> assertFalse(forwarded.get(), "缺少 common_user 的请求不能进入下游"),
                () -> assertEquals(1, roleQueries.get())
        );
    }

    private void invokeUploadFilter() {
        SaReactorFilter filter = new SaTokenConfigure().getSaReactorFilter();
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.post("/excel-parser/upload").build());
        filter.filter(exchange, ignored -> {
            forwarded.set(true);
            return Mono.empty();
        }).block();
    }
}
