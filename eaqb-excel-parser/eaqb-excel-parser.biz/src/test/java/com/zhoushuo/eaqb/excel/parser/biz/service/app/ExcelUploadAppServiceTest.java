package com.zhoushuo.eaqb.excel.parser.biz.service.app;

import com.alibaba.excel.EasyExcel;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.zhoushuo.eaqb.excel.parser.biz.domain.dataobject.ExcelPreUploadRecordDO;
import com.zhoushuo.eaqb.excel.parser.biz.domain.dataobject.FileInfoDO;
import com.zhoushuo.eaqb.excel.parser.biz.domain.mapper.ExcelPreUploadRecordDOMapper;
import com.zhoushuo.eaqb.excel.parser.biz.domain.mapper.FileInfoDOMapper;
import com.zhoushuo.eaqb.excel.parser.biz.model.dto.ExcelFileUploadDTO;
import com.zhoushuo.eaqb.excel.parser.biz.model.vo.ExcelFileUploadVO;
import com.zhoushuo.eaqb.excel.parser.biz.rpc.DistributedIdGeneratorRpcService;
import com.zhoushuo.eaqb.excel.parser.biz.rpc.OssRpcService;
import com.zhoushuo.eaqb.excel.parser.biz.service.support.ExcelFileRecordSupport;
import com.zhoushuo.eaqb.excel.parser.biz.util.ExcelTemplateValidator;
import com.zhoushuo.framework.biz.context.holder.LoginUserContextHolder;
import com.zhoushuo.framework.common.exception.BizException;
import com.zhoushuo.framework.common.response.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExcelUploadAppServiceTest {

    @Mock
    private OssRpcService ossRpcService;
    @Mock
    private FileInfoDOMapper fileInfoDOMapper;
    @Mock
    private DistributedIdGeneratorRpcService distributedIdGeneratorRpcService;
    @Mock
    private ExcelPreUploadRecordDOMapper excelPreUploadRecordDOMapper;
    @Mock
    private ExcelFileRecordSupport excelFileRecordSupport;

    @InjectMocks
    private ExcelUploadAppService excelUploadAppService;

    @AfterEach
    void tearDown() {
        LoginUserContextHolder.remove();
    }

    @Test
    void uploadExcelFile_validExcel_shouldReturnFileIdAndUploadedStatus() throws Exception {
        LoginUserContextHolder.setUserId(123L);
        when(distributedIdGeneratorRpcService.getFileId()).thenReturn("9001");
        when(ossRpcService.uploadExcel(any(), eq("9001.xlsx"))).thenReturn("excel/123/9001.xlsx");
        doAnswer(invocation -> {
            FileInfoDO fileInfoDO = invocation.getArgument(0);
            fileInfoDO.setObjectKey(invocation.getArgument(1));
            fileInfoDO.setStatus(ExcelFileRecordSupport.FILE_STATUS_UPLOADED);
            return null;
        }).when(excelFileRecordSupport).markUploadSuccess(any(FileInfoDO.class), eq("excel/123/9001.xlsx"));

        ExcelFileUploadDTO dto = new ExcelFileUploadDTO();
        dto.setFile(new MockMultipartFile(
                "file",
                "valid.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                buildExcelBytes(List.of(List.of("题目一", "A", "解析一")))
        ));

        Response<?> response = excelUploadAppService.uploadExcelFile(dto);

        assertTrue(response.isSuccess());
        ExcelFileUploadVO vo = (ExcelFileUploadVO) response.getData();
        assertEquals(9001L, vo.getFileId());
        assertEquals("UPLOADED", vo.getStatus());
        assertNull(vo.getPreUploadId());
        ArgumentCaptor<FileInfoDO> recordCaptor = ArgumentCaptor.forClass(FileInfoDO.class);
        verify(fileInfoDOMapper).insert(recordCaptor.capture());
        assertEquals(Boolean.FALSE, recordCaptor.getValue().getIsDeleted());
        verify(excelFileRecordSupport).markUploadSuccess(any(FileInfoDO.class), eq("excel/123/9001.xlsx"));
    }

    @Test
    void uploadExcelFile_invalidExcel_shouldReturnPreUploadIdAndFailStatus() throws Exception {
        LoginUserContextHolder.setUserId(123L);
        when(distributedIdGeneratorRpcService.getPreFileId()).thenReturn("7001");

        AtomicReference<ExcelPreUploadRecordDO> inserted = new AtomicReference<>();
        when(excelPreUploadRecordDOMapper.insert(any())).thenAnswer(invocation -> {
            inserted.set(invocation.getArgument(0));
            return 1;
        });

        ExcelFileUploadDTO dto = new ExcelFileUploadDTO();
        dto.setFile(new MockMultipartFile(
                "file",
                "invalid.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                buildExcelBytes(List.of(List.of("错 题", "A", "解析一")))
        ));

        Response<?> response = excelUploadAppService.uploadExcelFile(dto);

        assertTrue(response.isSuccess());
        ExcelFileUploadVO vo = (ExcelFileUploadVO) response.getData();
        assertEquals(7001L, vo.getPreUploadId());
        assertEquals("FAIL", vo.getVerifyStatus());
        assertNotNull(inserted.get());
        assertEquals("FAIL", inserted.get().getVerifyStatus());
    }

    @Test
    void uploadExcelFile_whenHeaderIsNotOnFirstRow_shouldReturnValidationFailure() throws Exception {
        LoginUserContextHolder.setUserId(123L);
        when(distributedIdGeneratorRpcService.getPreFileId()).thenReturn("7002");

        AtomicReference<ExcelPreUploadRecordDO> inserted = new AtomicReference<>();
        when(excelPreUploadRecordDOMapper.insert(any())).thenAnswer(invocation -> {
            inserted.set(invocation.getArgument(0));
            return 1;
        });

        ExcelFileUploadDTO dto = new ExcelFileUploadDTO();
        dto.setFile(new MockMultipartFile(
                "file",
                "header-not-first.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                buildRawExcelBytes(List.of(
                        List.of("", "", ""),
                        List.of("题目", "答案", "解析"),
                        List.of("题目一", "A", "解析一")
                ))
        ));

        Response<?> response = excelUploadAppService.uploadExcelFile(dto);

        assertTrue(response.isSuccess());
        ExcelFileUploadVO vo = (ExcelFileUploadVO) response.getData();
        assertEquals(7002L, vo.getPreUploadId());
        assertEquals("FAIL", vo.getVerifyStatus());
        assertNotNull(inserted.get());
        assertTrue(inserted.get().getErrorMessages().contains("第1行必须是表头"));
    }

    @Test
    void uploadExcelFile_whenOssUploadFails_shouldMarkUploadFailedAndPropagateOriginalBizException() throws Exception {
        LoginUserContextHolder.setUserId(123L);
        when(distributedIdGeneratorRpcService.getFileId()).thenReturn("9002");
        when(ossRpcService.uploadExcel(any(), eq("9002.xlsx")))
                .thenThrow(new BizException("OSS-2", "upload failed"));

        ExcelFileUploadDTO dto = new ExcelFileUploadDTO();
        dto.setFile(new MockMultipartFile(
                "file",
                "valid.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                buildExcelBytes(List.of(List.of("题目一", "A", "解析一")))
        ));

        BizException ex = assertThrows(BizException.class, () -> excelUploadAppService.uploadExcelFile(dto));

        assertEquals("OSS-2", ex.getErrorCode());
        assertEquals("upload failed", ex.getErrorMessage());
        verify(fileInfoDOMapper).insert(any(FileInfoDO.class));
        verify(excelFileRecordSupport).markUploadStatus(9002L, ExcelFileRecordSupport.FILE_STATUS_UPLOAD_FAILED, null);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("emptyDataCases")
    void uploadExcelFile_whenWorksheetHasNoData_shouldOnlySaveValidationFailure(
            String name, List<List<String>> rows) throws Exception {
        LoginUserContextHolder.setUserId(123L);
        when(distributedIdGeneratorRpcService.getPreFileId()).thenReturn("7004");
        ExcelFileUploadDTO dto = new ExcelFileUploadDTO();
        dto.setFile(new MockMultipartFile(
                "file", name + ".xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                buildRawExcelBytes(rows)
        ));

        Response<?> response = excelUploadAppService.uploadExcelFile(dto);

        assertTrue(response.isSuccess());
        ExcelFileUploadVO vo = (ExcelFileUploadVO) response.getData();
        assertEquals(7004L, vo.getPreUploadId());
        assertEquals("FAIL", vo.getVerifyStatus());
        assertNull(vo.getFileId());
        ArgumentCaptor<ExcelPreUploadRecordDO> recordCaptor = ArgumentCaptor.forClass(ExcelPreUploadRecordDO.class);
        verify(excelPreUploadRecordDOMapper).insert(recordCaptor.capture());
        assertEquals(7004L, recordCaptor.getValue().getId());
        assertEquals("FAIL", recordCaptor.getValue().getVerifyStatus());
        assertTrue(recordCaptor.getValue().getErrorMessages().contains("没有数据内容"));
        verify(distributedIdGeneratorRpcService, never()).getFileId();
        verify(fileInfoDOMapper, never()).insert(any(FileInfoDO.class));
        verify(ossRpcService, never()).uploadExcel(any(), any());
        verify(excelFileRecordSupport, never()).markUploadSuccess(any(FileInfoDO.class), any());
    }

    private static Stream<Arguments> emptyDataCases() {
        return Stream.of(
                Arguments.of("blank-sheet", List.of()),
                Arguments.of("header-only", List.of(List.of("题目", "答案", "解析"))),
                Arguments.of("header-and-blank-rows", List.of(
                        List.of("题目", "答案", "解析"),
                        List.of("", "", ""),
                        List.of(" ", "\t", " ")
                ))
        );
    }

    @Test
    void uploadExcelFile_whenErrorsAreTruncated_shouldLogActualCountAndKeepCappedDetails() throws Exception {
        LoginUserContextHolder.setUserId(123L);
        when(distributedIdGeneratorRpcService.getPreFileId()).thenReturn("7005");
        List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            rows.add(List.of("PRIVATE_CONTENT " + i, "PRIVATE_ANSWER " + i, "PRIVATE_ANALYSIS_" + i));
        }
        ExcelFileUploadDTO dto = new ExcelFileUploadDTO();
        dto.setFile(new MockMultipartFile(
                "file", "truncated-errors.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                buildExcelBytes(rows)
        ));

        List<ILoggingEvent> logs = captureValidationLogs(() -> {
            Response<?> response = excelUploadAppService.uploadExcelFile(dto);
            assertTrue(response.isSuccess());
            ExcelFileUploadVO vo = (ExcelFileUploadVO) response.getData();
            assertEquals(7005L, vo.getPreUploadId());
            assertEquals("FAIL", vo.getVerifyStatus());
            assertNull(vo.getFileId());
        });

        ArgumentCaptor<ExcelPreUploadRecordDO> recordCaptor = ArgumentCaptor.forClass(ExcelPreUploadRecordDO.class);
        verify(excelPreUploadRecordDOMapper).insert(recordCaptor.capture());
        String[] errors = recordCaptor.getValue().getErrorMessages().split("\\n");
        List<ILoggingEvent> summaries = logs.stream()
                .filter(event -> event.getFormattedMessage().contains("Excel校验完成"))
                .toList();
        assertAll(
                () -> assertEquals(200, errors.length),
                () -> assertTrue(errors[errors.length - 1].contains("已截断")),
                () -> assertTrue(logs.stream().noneMatch(event ->
                        event.getFormattedMessage().contains("PRIVATE_")), "截断后仍不得把正文打进日志"),
                () -> assertEquals(1, summaries.size()),
                () -> assertTrue(summaries.stream().anyMatch(event -> event.getLevel() == Level.INFO
                        && event.getFormattedMessage().matches(".*dataRows=101, errorCount=202, durationMs=\\d+.*")),
                        "汇总应记录全部202个错误，不使用截断后的明细条数")
        );
        verify(distributedIdGeneratorRpcService, never()).getFileId();
        verify(fileInfoDOMapper, never()).insert(any(FileInfoDO.class));
        verify(ossRpcService, never()).uploadExcel(any(), any());
        verify(excelFileRecordSupport, never()).markUploadSuccess(any(FileInfoDO.class), any());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("validationLogCases")
    void uploadExcelFile_shouldLogOneValidationSummaryWithoutWorkbookContent(
            String name, List<List<String>> rows, boolean valid, int expectedErrors) throws Exception {
        LoginUserContextHolder.setUserId(123L);
        if (valid) {
            when(distributedIdGeneratorRpcService.getFileId()).thenReturn("9003");
            when(ossRpcService.uploadExcel(any(), eq("9003.xlsx"))).thenReturn("excel/123/9003.xlsx");
        } else {
            when(distributedIdGeneratorRpcService.getPreFileId()).thenReturn("7003");
        }
        ExcelFileUploadDTO dto = new ExcelFileUploadDTO();
        dto.setFile(new MockMultipartFile(
                "file", name + ".xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                buildRawExcelBytes(rows)
        ));

        List<ILoggingEvent> logs = captureValidationLogs(() -> {
            Response<?> response = excelUploadAppService.uploadExcelFile(dto);
            assertTrue(response.isSuccess());
        });

        List<ILoggingEvent> summaries = logs.stream()
                .filter(event -> event.getFormattedMessage().contains("Excel校验完成"))
                .toList();
        assertAll(
                () -> assertTrue(logs.stream().noneMatch(event ->
                        event.getFormattedMessage().contains("PRIVATE_")), "校验日志不应包含工作表内容"),
                () -> assertEquals(1, summaries.size(), "每次校验应只有一条完成汇总"),
                () -> assertTrue(summaries.stream().anyMatch(event -> event.getLevel() == Level.INFO
                                && event.getFormattedMessage().matches(".*dataRows=2.*errorCount=" + expectedErrors
                                + ".*durationMs=\\d+.*")),
                        "汇总应包含不计表头和空行的数据行数、错误数和非负耗时")
        );
    }

    private static Stream<Arguments> validationLogCases() {
        return Stream.of(
                Arguments.of("valid", List.of(
                        List.of("题目", "答案", "解析"),
                        List.of("PRIVATE_CONTENT_ONE", "PRIVATE_ANSWER_ONE", "PRIVATE_ANALYSIS_ONE"),
                        List.of("", "", ""),
                        List.of("PRIVATE_CONTENT_TWO", "PRIVATE_ANSWER_TWO", "PRIVATE_ANALYSIS_TWO")
                ), true, 0),
                Arguments.of("invalid-content", List.of(
                        List.of("题目", "答案", "解析"),
                        List.of("PRIVATE_CONTENT ONE", "PRIVATE_ANSWER_ONE", "PRIVATE_ANALYSIS_ONE"),
                        List.of("", "", ""),
                        List.of("PRIVATE_CONTENT_TWO", "PRIVATE_ANSWER_TWO", "PRIVATE_ANALYSIS_TWO")
                ), false, 1),
                Arguments.of("invalid-header", List.of(
                        List.of("PRIVATE_HEADER", "答案", "解析"),
                        List.of("PRIVATE_CONTENT_ONE", "PRIVATE_ANSWER_ONE", "PRIVATE_ANALYSIS_ONE"),
                        List.of("", "", ""),
                        List.of("PRIVATE_CONTENT_TWO", "PRIVATE_ANSWER_TWO", "PRIVATE_ANALYSIS_TWO")
                ), false, 1)
        );
    }

    private static List<ILoggingEvent> captureValidationLogs(Runnable action) {
        Logger uploadLogger = (Logger) LoggerFactory.getLogger(ExcelUploadAppService.class);
        Logger validatorLogger = (Logger) LoggerFactory.getLogger(ExcelTemplateValidator.class);
        Level uploadLevel = uploadLogger.getLevel();
        Level validatorLevel = validatorLogger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        uploadLogger.setLevel(Level.INFO);
        validatorLogger.setLevel(Level.INFO);
        uploadLogger.addAppender(appender);
        validatorLogger.addAppender(appender);
        try {
            action.run();
            return List.copyOf(appender.list);
        } finally {
            uploadLogger.detachAppender(appender);
            validatorLogger.detachAppender(appender);
            uploadLogger.setLevel(uploadLevel);
            validatorLogger.setLevel(validatorLevel);
            appender.stop();
        }
    }

    private static byte[] buildExcelBytes(List<List<String>> rows) throws IOException {
        List<List<String>> head = Arrays.asList(
                List.of("题目"),
                List.of("答案"),
                List.of("解析")
        );
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            EasyExcel.write(out).head(head).sheet("Sheet1").doWrite(rows);
            return out.toByteArray();
        }
    }

    private static byte[] buildRawExcelBytes(List<List<String>> rows) throws IOException {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            EasyExcel.write(out).sheet("Sheet1").doWrite(rows);
            return out.toByteArray();
        }
    }
}
