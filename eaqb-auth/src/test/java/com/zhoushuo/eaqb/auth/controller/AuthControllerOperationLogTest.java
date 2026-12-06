package com.zhoushuo.eaqb.auth.controller;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.zhoushuo.eaqb.auth.model.vo.user.UserLoginReqVO;
import com.zhoushuo.eaqb.auth.service.AuthService;
import com.zhoushuo.framework.biz.operationlog.aspect.ApiOperationLog;
import com.zhoushuo.framework.biz.operationlog.aspect.ApiOperationLogAspect;
import com.zhoushuo.framework.common.response.Response;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthControllerOperationLogTest {

    private static final String TOKEN = "regression-fake-login-token";
    private static final String PASSWORD = "regression-fake-password";

    @Mock
    private AuthService authService;

    @InjectMocks
    private AuthController controller;

    @Test
    void login_shouldDisableResponseRecording() throws Exception {
        Method loginMethod = AuthController.class.getMethod("loginAndRegister", UserLoginReqVO.class);
        ApiOperationLog annotation = loginMethod.getAnnotation(ApiOperationLog.class);

        assertNotNull(annotation);
        assertFalse(annotation.recordResponse(), "登录响应中的令牌不应进入操作日志");
    }

    @Test
    void loginAspect_shouldKeepReturnValueAndOperationMetadataWithoutLoggingToken() throws Throwable {
        UserLoginReqVO request = UserLoginReqVO.builder()
                .phone("13800138000")
                .password(PASSWORD)
                .type(2)
                .build();
        Response<String> response = Response.success(TOKEN);
        when(authService.loginAndRegister(request)).thenReturn(response);
        Method loginMethod = AuthController.class.getMethod("loginAndRegister", UserLoginReqVO.class);

        LoggedInvocation invocation = invokeWithLogs(controller, loginMethod, new Object[]{request});
        String logs = String.join("\n", invocation.messages());

        assertAll(
                () -> assertSame(response, invocation.result(), "日志策略不能改变登录响应"),
                () -> assertEquals(2, invocation.messages().size()),
                () -> assertTrue(logs.contains("用户登录/注册")),
                () -> assertTrue(logs.contains("请求开始")),
                () -> assertTrue(logs.contains("请求结束")),
                () -> assertTrue(logs.contains("耗时")),
                () -> assertFalse(logs.contains(PASSWORD)),
                () -> assertFalse(logs.contains(TOKEN), "捕获的真实切面日志泄露了登录令牌")
        );
        verify(authService).loginAndRegister(request);
    }

    @Test
    void ordinaryOperation_shouldStillRecordResponseAndMaskRequestPasswordByDefault() throws Throwable {
        OrdinaryController ordinaryController = new OrdinaryController();
        Method method = OrdinaryController.class.getMethod("query", Map.class);
        ApiOperationLog annotation = method.getAnnotation(ApiOperationLog.class);

        LoggedInvocation invocation = invokeWithLogs(ordinaryController, method,
                new Object[]{Map.of("password", PASSWORD)});
        String logs = String.join("\n", invocation.messages());

        assertAll(
                () -> assertTrue(annotation.recordResponse()),
                () -> assertTrue(logs.contains("public-result"), "普通接口应保持原有出参日志"),
                () -> assertFalse(logs.contains(PASSWORD)),
                () -> assertTrue(logs.contains("****"))
        );
    }

    private static LoggedInvocation invokeWithLogs(Object target, Method method, Object[] args) throws Throwable {
        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        MethodSignature signature = mock(MethodSignature.class);
        when(joinPoint.getTarget()).thenReturn(target);
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getArgs()).thenReturn(args);
        when(signature.getName()).thenReturn(method.getName());
        when(signature.getMethod()).thenReturn(method);
        when(joinPoint.proceed()).thenAnswer(ignored -> method.invoke(target, args));

        Logger logger = (Logger) LoggerFactory.getLogger(ApiOperationLogAspect.class);
        Level previousLevel = logger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        logger.setLevel(Level.INFO);
        try {
            Object result = new ApiOperationLogAspect().doAround(joinPoint);
            verify(joinPoint).proceed();
            List<String> messages = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
            return new LoggedInvocation(result, messages);
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
            appender.stop();
        }
    }

    private record LoggedInvocation(Object result, List<String> messages) {
    }

    public static class OrdinaryController {
        @ApiOperationLog(description = "普通查询")
        public Response<String> query(Map<String, String> request) {
            return Response.success("public-result");
        }
    }
}
