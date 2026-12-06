package com.zhoushuo.eaqb.question.bank.biz.controller;

import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionOutboxEventDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionProcessTaskDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.enums.ResponseCodeEnum;
import com.zhoushuo.eaqb.question.bank.biz.exception.GlobalExceptionHandler;
import com.zhoushuo.eaqb.question.bank.biz.model.vo.FailedOutboxEventVO;
import com.zhoushuo.eaqb.question.bank.biz.service.impl.QuestionOutboxAdminAppService;
import com.zhoushuo.eaqb.question.bank.biz.service.impl.QuestionOutboxAdminRetryLogWriter;
import com.zhoushuo.framework.common.response.Response;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.MethodValidationInterceptor;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class QuestionAdminControllerTest {
    private final QuestionOutboxAdminAppService service = mock(QuestionOutboxAdminAppService.class);
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new QuestionAdminController(service)).build();
    }

    @Test
    void list_withoutParameters_shouldUseDefaultPageAndPreserveArrayResponse() throws Exception {
        when(service.listFailedOutboxEvents(1, 20)).thenReturn(Response.success(
                List.of(FailedOutboxEventVO.builder().eventId(9001L).build())));

        mvc.perform(get("/question/admin/outbox/failed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].eventId").value("9001"));

        verify(service).listFailedOutboxEvents(1, 20);
    }

    @Test
    void list_withPageParameters_shouldForwardRequestedPage() throws Exception {
        when(service.listFailedOutboxEvents(2, 3)).thenReturn(Response.success(List.of()));

        mvc.perform(get("/question/admin/outbox/failed").param("pageNum", "2").param("pageSize", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data").isEmpty());

        verify(service).listFailedOutboxEvents(2, 3);
    }

    @ParameterizedTest
    @CsvSource({"0,20", "-1,20", "1,0", "1,-1", "1,101"})
    void list_invalidPaginationWithMethodValidation_shouldReturnParameterErrorWithoutQuery(
            int pageNum, int pageSize) throws Exception {
        QuestionOutboxEventDOMapper events = mock(QuestionOutboxEventDOMapper.class);
        QuestionProcessTaskDOMapper tasks = mock(QuestionProcessTaskDOMapper.class);
        QuestionDOMapper questions = mock(QuestionDOMapper.class);
        QuestionOutboxAdminRetryLogWriter retryLogWriter = mock(QuestionOutboxAdminRetryLogWriter.class);
        QuestionOutboxAdminAppService realService = new QuestionOutboxAdminAppService(
                events, tasks, questions, retryLogWriter);

        try (ValidatorFactory validators = Validation.buildDefaultValidatorFactory()) {
            ProxyFactory proxyFactory = new ProxyFactory(new QuestionAdminController(realService));
            proxyFactory.setProxyTargetClass(true);
            proxyFactory.addAdvice(new MethodValidationInterceptor(validators.getValidator()));
            QuestionAdminController controller = (QuestionAdminController) proxyFactory.getProxy();
            MockMvc validatingMvc = MockMvcBuilders.standaloneSetup(controller)
                    .setControllerAdvice(new GlobalExceptionHandler())
                    .build();

            validatingMvc.perform(get("/question/admin/outbox/failed")
                            .param("pageNum", String.valueOf(pageNum))
                            .param("pageSize", String.valueOf(pageSize)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.errorCode").value(ResponseCodeEnum.PARAM_NOT_VALID.getErrorCode()));

            verifyNoInteractions(events, tasks, questions, retryLogWriter);
        }
    }
}
