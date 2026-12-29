package com.zhoushuo.eaqb.excel.parser.biz.util;

import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExcelTemplateValidatorTest {

    @Test
    void validate_whenWorksheetIsCompletelyBlank_shouldRejectMissingHeaderAndData() throws IOException {
        ExcelTemplateValidator validator = validate(List.of());

        assertFalse(validator.isValid());
        assertTrue(validator.getErrorMessages().stream().anyMatch(error -> error.contains("表头")));
        assertTrue(validator.getErrorMessages().stream().anyMatch(error -> error.contains("没有数据内容")));
    }

    @Test
    void validate_whenWorksheetHasOnlyHeader_shouldRejectMissingData() throws IOException {
        ExcelTemplateValidator validator = validate(List.of(List.of("题目", "答案", "解析")));

        assertFalse(validator.isValid());
        assertTrue(validator.getErrorMessages().stream().anyMatch(error -> error.contains("没有数据内容")));
    }

    @Test
    void validate_whenHeaderIsFollowedOnlyByBlankRows_shouldRejectMissingData() throws IOException {
        ExcelTemplateValidator validator = validate(List.of(
                List.of("题目", "答案", "解析"),
                List.of("", "", ""),
                List.of(" ", "\t", " ")
        ));

        assertFalse(validator.isValid());
        assertTrue(validator.getErrorMessages().stream().anyMatch(error -> error.contains("没有数据内容")));
    }

    @Test
    void validate_whenQuestionsAreSeparatedByBlankRows_shouldAcceptData() throws IOException {
        ExcelTemplateValidator validator = validate(List.of(
                List.of("题目", "答案", "解析"),
                List.of("题目一", "A", "解析一"),
                List.of("", "", ""),
                List.of("题目二", "B", "解析二")
        ));

        assertTrue(validator.isValid());
        assertTrue(validator.getErrorMessages().isEmpty());
    }

    @Test
    void validate_whenExtraColumnsAreSparse_shouldReportActualColumnNumbersInOrder() throws IOException {
        int lastColumnIndex = SpreadsheetVersion.EXCEL2007.getLastColumnIndex();
        ExcelTemplateValidator validator = validate(sheet -> {
            addTextRow(sheet, 0, List.of("题目", "答案", "解析"));
            Row row = sheet.createRow(1);
            row.createCell(2).setCellValue("解析");
            row.createCell(7).setCellValue("额外数据一");
            row.createCell(lastColumnIndex).setCellValue("额外数据二");
        });

        assertEquals(1, validator.getDataRowCount());
        assertEquals(4, validator.getErrorCount());
        assertEquals(List.of(
                "第2行第1列: 题目不能为空",
                "第2行: 有解析时必须要有答案",
                "第2行第8列: 发现额外数据，请删除多余列",
                "第2行第16384列: 发现额外数据，请删除多余列"
        ), validator.getErrorMessages());
    }

    @Test
    void validate_whenCellsContainNumbersAndBooleans_shouldAcceptData() throws IOException {
        ExcelTemplateValidator validator = validate(sheet -> {
            addTextRow(sheet, 0, List.of("题目", "答案", "解析"));
            Row row = sheet.createRow(1);
            row.createCell(0).setCellValue(123);
            row.createCell(1).setCellValue(true);
            row.createCell(2).setCellValue("解析");
        });

        assertTrue(validator.isValid());
        assertEquals(1, validator.getDataRowCount());
    }

    @Test
    void validate_whenErrorsAreTruncated_shouldKeepCountingAllRowsAndErrors() throws IOException {
        ExcelTemplateValidator validator = validate(sheet -> {
            addTextRow(sheet, 0, List.of("题目", "答案", "解析"));
            for (int i = 1; i <= 202; i++) {
                sheet.createRow(i).createCell(1).setCellValue("答案");
            }
        });

        List<String> messages = validator.getErrorMessages();
        assertEquals(202, validator.getDataRowCount());
        assertEquals(202, validator.getErrorCount());
        assertEquals(200, messages.size());
        assertEquals("第200行第1列: 题目不能为空", messages.get(198));
        assertEquals("错误数量过多，已截断展示（最多200条）", messages.get(199));
    }

    private static ExcelTemplateValidator validate(List<List<String>> rows) throws IOException {
        return validate(sheet -> {
            for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
                addTextRow(sheet, rowIndex, rows.get(rowIndex));
            }
        });
    }

    private static void addTextRow(Sheet sheet, int rowIndex, List<String> values) {
        Row row = sheet.createRow(rowIndex);
        for (int columnIndex = 0; columnIndex < values.size(); columnIndex++) {
            row.createCell(columnIndex).setCellValue(values.get(columnIndex));
        }
    }

    private static ExcelTemplateValidator validate(Consumer<Sheet> fillSheet) throws IOException {
        byte[] bytes;
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            fillSheet.accept(workbook.createSheet("Sheet1"));
            workbook.write(out);
            bytes = out.toByteArray();
        }
        ExcelTemplateValidator validator = new ExcelTemplateValidator();
        try (ByteArrayInputStream inputStream = new ByteArrayInputStream(bytes)) {
            validator.validate(inputStream);
        }
        return validator;
    }
}
