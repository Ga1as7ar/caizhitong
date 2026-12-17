package com.caizhitong.domain.vo;

import java.util.ArrayList;
import java.util.List;

/** Excel 批量导入结果。 */
public record ImportResult(int success, int failed, List<RowError> errors) {
    public record RowError(int row, String message) {
    }

    public static ImportResult of(int success, List<RowError> errors) {
        return new ImportResult(success, errors.size(), errors);
    }

    public static ImportResult empty() {
        return new ImportResult(0, 0, new ArrayList<>());
    }
}
