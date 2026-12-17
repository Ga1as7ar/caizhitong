package com.caizhitong.module.report.dto;

import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

/** 报表查询条件(各报表按需使用其中字段)。 */
@Data
public class ReportQuery {
    private String semesterCode;
    private String courseCode;
    private Long categoryId;
    private String projectNo;
    private Long userId;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate from;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate to;
    /** xlsx | pdf */
    private String format = "xlsx";
}
