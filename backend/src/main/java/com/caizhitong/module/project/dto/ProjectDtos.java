package com.caizhitong.module.project.dto;

import com.caizhitong.common.api.PageQuery;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 项目/课程、学期 DTO(docs/API.md §5)。 */
public final class ProjectDtos {
    private ProjectDtos() {
    }

    public static final String TYPE_REGEX = "TEACHING|RESEARCH|OTHER";

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class ProjectQuery extends PageQuery {
        private String keyword;
        @Pattern(regexp = TYPE_REGEX, message = "项目类型取值无效")
        private String type;
        private Boolean enabled;
    }

    public record ProjectReq(
            @NotBlank(message = "项目号不能为空") @Size(max = 32)
            @Pattern(regexp = "^[A-Za-z0-9_\\-.]+$", message = "项目号仅支持字母数字及 _-.") String projectNo,
            @NotBlank(message = "项目名称不能为空") @Size(max = 128) String name,
            @NotBlank(message = "项目类型不能为空") @Pattern(regexp = TYPE_REGEX, message = "项目类型取值无效") String type,
            @Size(max = 32) String courseCode,
            Long ownerId,
            @DecimalMin(value = "0", message = "预算不能为负") @Digits(integer = 12, fraction = 2) BigDecimal budgetAmount,
            @Size(max = 64) String fundCode,
            LocalDate startDate,
            LocalDate endDate,
            Boolean enabled) {
    }

    /** 项目视图。usedAmount = 该项目 OUT 金额 − RETURN 金额。 */
    @Data
    public static class ProjectVO {
        private Long id;
        private String projectNo;
        private String name;
        private String type;
        private String courseCode;
        private Long ownerId;
        private String ownerName;
        private BigDecimal budgetAmount;
        private BigDecimal usedAmount;
        private String fundCode;
        private LocalDate startDate;
        private LocalDate endDate;
        private Boolean enabled;
    }

    public record ProjectOption(String projectNo, String name, String type, String courseCode) {
    }

    public record SemesterReq(
            @NotBlank(message = "学期编码不能为空") @Size(max = 16)
            @Pattern(regexp = "^\\d{4}-\\d{4}-[1-3]$", message = "学期编码格式应为 2026-2027-1") String code,
            @NotBlank(message = "学期名称不能为空") @Size(max = 64) String name,
            @NotNull(message = "开始日期不能为空") LocalDate startDate,
            @NotNull(message = "结束日期不能为空") LocalDate endDate,
            Boolean isCurrent) {
    }

    public record SemesterVO(Long id, String code, String name, LocalDate startDate, LocalDate endDate,
                             Boolean isCurrent) {
    }
}
