package com.zhoushuo.eaqb.distributed.id.generator.biz.core.segment;

import com.zhoushuo.eaqb.distributed.id.generator.biz.core.common.Result;
import com.zhoushuo.eaqb.distributed.id.generator.biz.core.common.Status;
import com.zhoushuo.eaqb.distributed.id.generator.biz.core.segment.dao.IDAllocDao;
import com.zhoushuo.eaqb.distributed.id.generator.biz.core.segment.model.LeafAlloc;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SegmentIDGenImplTest {

    private static final String USER_TAG = "leaf-segment-user-id";
    private static final String FILE_TAG = "leaf-segment-file-id";

    private final IDAllocDao dao = mock(IDAllocDao.class);
    private final SegmentIDGenImpl generator = new SegmentIDGenImpl();

    @Test
    void refreshRemovesLastTagWhenDatabaseReturnsNoTags() {
        initWithUserTag();
        when(dao.getAllTags()).thenReturn(List.of());

        refresh();

        assertTrue(generator.getCache().isEmpty());
        assertEquals(Status.EXCEPTION, generator.get(USER_TAG).getStatus());
    }

    @Test
    void refreshReusesExistingBufferWhenAnotherTagIsAdded() {
        initWithUserTag();
        var originalBuffer = generator.getCache().get(USER_TAG);
        when(dao.getAllTags()).thenReturn(List.of(USER_TAG, FILE_TAG));

        refresh();

        assertSame(originalBuffer, generator.getCache().get(USER_TAG));
        assertEquals(FILE_TAG, generator.getCache().get(FILE_TAG).getKey());
    }

    @Test
    void refreshKeepsLastSnapshotWhenDatabaseQueryFails() {
        initWithUserTag();
        var originalBuffer = generator.getCache().get(USER_TAG);
        when(dao.getAllTags()).thenThrow(new IllegalStateException("Database unavailable"));

        refresh();

        assertSame(originalBuffer, generator.getCache().get(USER_TAG));
    }

    @Test
    void getCompletesWithExistingSegmentWhenRefreshRemovesTagDuringInitialization() {
        initWithUserTag();
        when(dao.updateMaxIdAndGetLeafAlloc(USER_TAG)).thenAnswer(invocation -> {
            when(dao.getAllTags()).thenReturn(List.of(FILE_TAG));
            refresh();
            LeafAlloc reservation = new LeafAlloc();
            reservation.setKey(USER_TAG);
            reservation.setMaxId(200);
            reservation.setStep(100);
            return reservation;
        });

        Result issued = generator.get(USER_TAG);

        assertEquals(Status.SUCCESS, issued.getStatus());
        assertEquals(100, issued.getId());
        assertEquals(Status.EXCEPTION, generator.get(USER_TAG).getStatus());
        assertEquals(List.of(FILE_TAG), List.copyOf(generator.getCache().keySet()));
    }

    private void initWithUserTag() {
        generator.setDao(dao);
        when(dao.getAllTags()).thenReturn(List.of(USER_TAG));
        refresh();
        ReflectionTestUtils.setField(generator, "initOK", true);
    }

    private void refresh() {
        ReflectionTestUtils.invokeMethod(generator, "updateCacheFromDb");
    }
}
