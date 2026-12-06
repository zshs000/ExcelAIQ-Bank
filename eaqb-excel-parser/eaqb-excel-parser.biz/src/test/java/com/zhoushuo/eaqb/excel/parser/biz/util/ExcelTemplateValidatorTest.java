package com.zhoushuo.eaqb.excel.parser.biz.util;

import com.alibaba.excel.EasyExcel;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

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

    private static ExcelTemplateValidator validate(List<List<String>> rows) throws IOException {
        byte[] bytes;
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Sheet1");
            for (int rowIndex = 0; rowIndex < rows.size(); rowIndex++) {
                Row row = sheet.createRow(rowIndex);
                List<String> values = rows.get(rowIndex);
                for (int columnIndex = 0; columnIndex < values.size(); columnIndex++) {
                    row.createCell(columnIndex).setCellValue(values.get(columnIndex));
                }
            }
            workbook.write(out);
            bytes = out.toByteArray();
        }
        ExcelTemplateValidator validator = new ExcelTemplateValidator();
        try (ByteArrayInputStream inputStream = new ByteArrayInputStream(bytes)) {
            EasyExcel.read(inputStream, validator).sheet().headRowNumber(0).doRead();
        }
        return validator;
    }
}
