package com.zhoushuo.eaqb.question.bank.biz.service.impl;

import com.zhoushuo.eaqb.question.bank.biz.domain.dataobject.QuestionDO;
import com.zhoushuo.eaqb.question.bank.biz.domain.dataobject.QuestionValidationRecordDO;
import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionProcessTaskDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionValidationRecordDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.enums.ResponseCodeEnum;
import com.zhoushuo.eaqb.question.bank.biz.model.dto.ReviewQuestionRequestDTO;
import com.zhoushuo.framework.common.response.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuestionReviewAppServiceTest {

    @Mock
    private QuestionDOMapper questionDOMapper;
    @Mock
    private QuestionValidationRecordDOMapper questionValidationRecordDOMapper;
    @Mock
    private QuestionProcessTaskDOMapper questionProcessTaskDOMapper;
    @Mock
    private QuestionAccessSupport questionAccessSupport;
    @InjectMocks
    private QuestionReviewAppService questionReviewAppService;

    @BeforeEach
    void setUp() {
        when(questionAccessSupport.requireCurrentUserId()).thenReturn(123L);
        when(questionDOMapper.selectByPrimaryKey(782L)).thenReturn(
                QuestionDO.builder().id(782L).createdBy(123L).processStatus("REVIEW_PENDING")
                        .lastReviewMode("VALIDATE").answer("原答案").build());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void applyAi_withBlankSuggestion_shouldRejectWithoutUpdatingQuestionOrRecord(String suggestion) {
        stubPendingValidationRecord(suggestion);

        Response<?> response = questionReviewAppService.reviewQuestion(782L, request("APPLY_AI"));

        assertAll(
                () -> assertFalse(response.isSuccess()),
                () -> assertEquals(ResponseCodeEnum.PARAM_NOT_VALID.getErrorCode(), response.getErrorCode()),
                () -> verify(questionDOMapper, never()).transitStatusAndAnswer(
                        anyLong(), anyString(), anyString(), nullable(String.class)),
                () -> verify(questionDOMapper, never()).transitStatus(anyLong(), anyString(), anyString()),
                () -> verify(questionValidationRecordDOMapper, never()).updateReviewOutcome(
                        anyLong(), anyString(), anyString(), anyLong(), any(LocalDateTime.class))
        );
    }

    @ParameterizedTest
    @MethodSource("decisionsThatPreserveOriginalAnswer")
    void keepOrReject_withBlankSuggestion_shouldRemainAvailable(String decision, String suggestion) {
        stubPendingValidationRecord(suggestion);
        String targetStatus = "REJECT".equals(decision) ? "WAITING" : "COMPLETED";
        String reviewStatus = "REJECT".equals(decision) ? "DISCARDED" : "REVIEWED";
        when(questionDOMapper.transitStatus(782L, "REVIEW_PENDING", targetStatus)).thenReturn(1);
        when(questionValidationRecordDOMapper.updateReviewOutcome(
                eq(9002L), eq(reviewStatus), eq(decision), eq(123L), any(LocalDateTime.class))).thenReturn(1);

        Response<?> response = questionReviewAppService.reviewQuestion(782L, request(decision));

        assertTrue(response.isSuccess());
        verify(questionDOMapper).transitStatus(782L, "REVIEW_PENDING", targetStatus);
        verify(questionDOMapper, never()).transitStatusAndAnswer(
                anyLong(), anyString(), anyString(), nullable(String.class));
        verify(questionValidationRecordDOMapper).updateReviewOutcome(
                eq(9002L), eq(reviewStatus), eq(decision), eq(123L), any(LocalDateTime.class));
    }

    private void stubPendingValidationRecord(String suggestion) {
        when(questionValidationRecordDOMapper.selectLatestPendingByQuestionId(782L)).thenReturn(
                QuestionValidationRecordDO.builder().id(9002L).questionId(782L)
                        .aiSuggestedAnswer(suggestion).reviewStatus("PENDING").build());
    }

    private static Stream<Arguments> decisionsThatPreserveOriginalAnswer() {
        return Stream.of("KEEP_ORIGINAL", "REJECT").flatMap(decision ->
                Stream.of(null, "", "   ").map(suggestion -> Arguments.of(decision, suggestion)));
    }

    private static ReviewQuestionRequestDTO request(String decision) {
        ReviewQuestionRequestDTO request = new ReviewQuestionRequestDTO();
        request.setDecision(decision);
        return request;
    }
}
