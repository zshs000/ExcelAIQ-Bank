package com.zhoushuo.eaqb.question.bank.biz.service.impl;

import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.github.pagehelper.PageInfo;
import com.zhoushuo.eaqb.question.bank.biz.domain.dataobject.QuestionDO;
import com.zhoushuo.eaqb.question.bank.biz.domain.mapper.QuestionDOMapper;
import com.zhoushuo.eaqb.question.bank.biz.enums.ResponseCodeEnum;
import com.zhoushuo.eaqb.question.bank.biz.model.dto.QuestionPageQueryDTO;
import com.zhoushuo.eaqb.question.bank.biz.model.vo.QuestionVO;
import com.zhoushuo.framework.common.exception.BizException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class QuestionCrudAppServiceTest {
    @Mock
    private QuestionDOMapper mapper;
    @Mock
    private QuestionAccessSupport accessSupport;
    @InjectMocks
    private QuestionCrudAppService service;

    @AfterEach
    void tearDown() {
        PageHelper.clearPage();
    }

    @Test
    void pageQuestions_shouldPreserveTotalAndNavigationWhenConvertingRows() {
        when(accessSupport.requireCurrentUserId()).thenReturn(123L);
        Page<QuestionDO> rows = new Page<>(2, 10);
        rows.setTotal(25);
        for (long id = 11; id <= 20; id++) {
            rows.add(QuestionDO.builder().id(id).content("question " + id).createdBy(123L).build());
        }
        when(mapper.selectByExample(any())).thenReturn(rows);

        PageInfo<?> result = (PageInfo<?>) service.pageQuestions(pageRequest()).getData();

        assertEquals(25, result.getTotal());
        assertEquals(2, result.getPageNum());
        assertEquals(10, result.getPageSize());
        assertEquals(3, result.getPages());
        assertEquals(11, result.getStartRow());
        assertEquals(20, result.getEndRow());
        assertEquals(1, result.getPrePage());
        assertEquals(3, result.getNextPage());
        assertTrue(result.isHasPreviousPage());
        assertTrue(result.isHasNextPage());
        assertArrayEquals(new int[]{1, 2, 3}, result.getNavigatepageNums());
        QuestionVO first = assertInstanceOf(QuestionVO.class, result.getList().get(0));
        assertEquals(11L, first.getId());
        assertEquals("question 11", first.getContent());
        assertNull(PageHelper.getLocalPage());
    }

    @Test
    void pageQuestions_rejectedUser_shouldNotLeakPaginationToNextRequest() {
        BizException failure = new BizException(ResponseCodeEnum.NO_PERMISSION);
        when(accessSupport.requireCurrentUserId()).thenThrow(failure);

        assertSame(failure, assertThrows(BizException.class, () -> service.pageQuestions(pageRequest())));
        assertNull(PageHelper.getLocalPage());
        verifyNoInteractions(mapper);
    }

    @Test
    void pageQuestions_queryFailure_shouldClearPagination() {
        when(accessSupport.requireCurrentUserId()).thenReturn(123L);
        when(mapper.selectByExample(any())).thenThrow(new IllegalStateException("query failed"));

        assertThrows(IllegalStateException.class, () -> service.pageQuestions(pageRequest()));
        assertNull(PageHelper.getLocalPage());
    }

    @Test
    void deleteQuestions_shouldNotLoadEntireUserQuestionBank() {
        when(accessSupport.requireCurrentUserId()).thenReturn(123L);

        service.deleteQuestions(List.of(1L, 2L));

        verify(mapper, never()).selectByExample(any());
        verify(mapper).selectDeleteCandidates(List.of(1L, 2L), 123L);
    }

    @Test
    void deleteQuestions_shouldPreserveBusinessError() {
        BizException failure = new BizException(ResponseCodeEnum.NO_PERMISSION);
        when(accessSupport.requireCurrentUserId()).thenThrow(failure);

        assertSame(failure, assertThrows(BizException.class, () -> service.deleteQuestions(List.of(1L))));
        verifyNoInteractions(mapper);
    }

    private QuestionPageQueryDTO pageRequest() {
        QuestionPageQueryDTO request = new QuestionPageQueryDTO();
        request.setPage(2);
        request.setPageSize(10);
        return request;
    }
}
