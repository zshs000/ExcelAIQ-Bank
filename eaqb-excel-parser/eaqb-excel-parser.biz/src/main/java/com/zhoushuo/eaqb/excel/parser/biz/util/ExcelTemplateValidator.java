package com.zhoushuo.eaqb.excel.parser.biz.util;

import com.alibaba.excel.EasyExcel;
import com.alibaba.excel.context.AnalysisContext;
import com.alibaba.excel.event.AnalysisEventListener;
import com.alibaba.excel.metadata.data.ReadCellData;
import com.alibaba.excel.util.ConverterUtils;
import org.apache.commons.lang3.StringUtils;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Excel 模板与内容校验监听器（上传阶段使用）。
 *
 * 处理方式：
 * 1. 基于 EasyExcel 的事件回调按行处理，避免一次性加载整表。
 * 2. 发现单行错误时不中断，持续收集后续行错误，便于一次性反馈。
 * 3. 错误总量设上限，防止超大文件导致错误列表无限膨胀。
 */
public class ExcelTemplateValidator extends AnalysisEventListener<Map<Integer, ReadCellData<?>>> {

    // 错误明细最大保留条数，超出后使用“已截断”提示替换最后一条。
    private static final int MAX_ERROR_MESSAGES = 200;
    private static final List<String> REQUIRED_HEADERS = List.of("题目", "答案", "解析");
    private final List<String> errorMessages = new ArrayList<>();
    // 上传模板约定第 1 行必须是表头，不接受前置空行或其他占位内容。
    private boolean headerChecked = false;
    // 不含表头和空行；校验失败的数据行也计入。
    private int dataRowCount = 0;
    private int errorCount = 0;
    // 标记是否已经发生错误截断，避免重复写入截断提示。
    private boolean errorTruncated = false;

    /** 读取第一个工作表，输入流由调用方关闭。 */
    public void validate(InputStream inputStream) {
        // 默认监听器会为缺失列补空值。校验只需要实际读取到的单元格。
        EasyExcel.read(inputStream, this)
                .useDefaultListener(false)
                .autoCloseStream(false)
                .sheet()
                .headRowNumber(0)
                .doRead();
    }

    @Override
    public void invoke(Map<Integer, ReadCellData<?>> data, AnalysisContext context) {
        int rowIndex = context.readRowHolder().getRowIndex();
        int rowNum = rowIndex + 1;
        var converters = context.readSheetHolder().converterMap();
        String[] requiredCells = new String[REQUIRED_HEADERS.size()];
        List<Integer> extraColumns = null;
        int lastColumn = -1;

        for (var entry : data.entrySet()) {
            int column = entry.getKey();
            lastColumn = Math.max(lastColumn, column);
            String value = (String) ConverterUtils.convertToJavaObject(
                    entry.getValue(), null, null, converters, context, rowIndex, column);
            if (column < requiredCells.length) {
                requiredCells[column] = value;
            } else if (StringUtils.isNotBlank(value)) {
                if (extraColumns == null) {
                    extraColumns = new ArrayList<>();
                }
                extraColumns.add(column);
            }
        }

        if (extraColumns == null && StringUtils.isAllBlank(requiredCells)) {
            return;
        }

        // 第一个被读取到的非空行必须就是第 1 行表头。
        if (!headerChecked) {
            if (rowNum != 1) {
                addError("第1行必须是表头，不允许前置空行或其他内容");
            }
            checkHeaders(requiredCells, lastColumn, rowNum);
            headerChecked = true;
            return;
        }

        // 校验内容行
        dataRowCount++;
        validateContent(requiredCells, extraColumns, rowNum);
    }

    /**
     * 严格检查标题行
     * 约定第 1-3 列必须严格为：题目、答案、解析。
     */
    private void checkHeaders(String[] headers, int lastColumn, int rowNum) {
        if (lastColumn < REQUIRED_HEADERS.size() - 1) {
            addError("第%d行: 标题行缺少必要的列，必须是：题目、答案、解析", rowNum);
            return;
        }

        for (int i = 0; i < REQUIRED_HEADERS.size(); i++) {
            String expected = REQUIRED_HEADERS.get(i);
            String actual = headers[i];

            if (!expected.equals(actual)) {
                addError("第%d行第%d列: 标题应该是'%s'，实际是'%s'", rowNum, i + 1, expected, actual);
            }
        }
    }

    /**
     * 校验内容行
     * 当前规则包含：
     * - 题目必填；
     * - 内容不允许包含空格；
     * - 有解析时必须有答案；
     * - 不允许出现多余非空列。
     */
    private void validateContent(String[] data, List<Integer> extraColumns, int rowNum) {
        String question = data[0];
        String answer = data[1];
        String analysis = data[2];

        // 题目列不能为空
        if (StringUtils.isBlank(question)) {
            addError("第%d行第1列: 题目不能为空", rowNum);
        } else {
            checkNoSpaces(question, rowNum, 1, "题目");
        }

        if (StringUtils.isNotBlank(answer)) {
            checkNoSpaces(answer, rowNum, 2, "答案");
        }

        if (StringUtils.isNotBlank(analysis)) {
            if (StringUtils.isBlank(answer)) {
                addError("第%d行: 有解析时必须要有答案", rowNum);
            }
            checkNoSpaces(analysis, rowNum, 3, "解析");
        }

        if (extraColumns != null) {
            extraColumns.sort(Integer::compareTo);
            for (int column : extraColumns) {
                addError("第%d行第%d列: 发现额外数据，请删除多余列", rowNum, column + 1);
            }
        }
    }

    /**
     * 检查字符串中不能包含空格
     */
    private void checkNoSpaces(String content, int rowNum, int colNum, String fieldName) {
        if (content.contains(" ")) {
            addError("第%d行第%d列(%s): 不能包含空格", rowNum, colNum, fieldName);
        }
    }

    @Override
    public void doAfterAllAnalysed(AnalysisContext context) {
        if (!headerChecked) {
            addError("第1行必须是表头，必须是：题目、答案、解析");
        }
        if (dataRowCount == 0) {
            addError("文件没有数据内容，请至少添加一行题目");
        }
    }

    /**
     * 统一错误收集入口：错误条数最多保留 MAX_ERROR_MESSAGES 条。
     * 超过上限时，将最后一条替换为“已截断”提示，避免错误明细无限膨胀。
     */
    private void addError(String message, Object... args) {
        errorCount++;
        if (errorMessages.size() < MAX_ERROR_MESSAGES) {
            errorMessages.add(args.length == 0 ? message : String.format(message, args));
            return;
        }
        if (!errorTruncated) {
            errorMessages.set(MAX_ERROR_MESSAGES - 1,
                    String.format("错误数量过多，已截断展示（最多%d条）", MAX_ERROR_MESSAGES));
            errorTruncated = true;
        }
    }

    /**
     * 获取校验结果
     */
    public boolean isValid() {
        return errorMessages.isEmpty();
    }

    public int getDataRowCount() {
        return dataRowCount;
    }

    public int getErrorCount() {
        return errorCount;
    }

    /**
     * 获取错误信息
     */
    public List<String> getErrorMessages() {
        return new ArrayList<>(errorMessages);
    }

    /**
     * 获取格式化的错误报告
     */
    public String getFormattedErrorReport() {
        if (errorMessages.isEmpty()) {
            return "✅ 文件格式正确，没有发现错误";
        }

        StringBuilder report = new StringBuilder();
        report.append("❌ 发现 ").append(errorMessages.size()).append(" 个错误：\n\n");

        for (int i = 0; i < errorMessages.size(); i++) {
            report.append(i + 1).append(". ").append(errorMessages.get(i)).append("\n");
        }

        report.append("\n修改建议：\n");
        report.append("1. 确保标题行严格为：题目、答案、解析\n");
        report.append("2. 所有内容中不能包含空格\n");
        report.append("3. 题目不能为空\n");
        report.append("4. 有解析时必须有答案\n");
        report.append("5. 删除多余的数据列\n");

        return report.toString();
    }
}
