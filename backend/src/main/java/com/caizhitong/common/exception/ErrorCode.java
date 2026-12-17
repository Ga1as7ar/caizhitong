package com.caizhitong.common.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * 业务错误码。前端依据 code 做差异化提示, HTTP 状态码用于网关/监控。
 * 号段: 1xxx 通用, 2xxx 认证权限, 3xxx 基础资料, 4xxx 库存业务, 5xxx 报表/文件/通知。
 */
@Getter
public enum ErrorCode {
    // 通用
    BAD_REQUEST(1000, HttpStatus.BAD_REQUEST, "请求参数错误"),
    VALIDATION_FAILED(1001, HttpStatus.BAD_REQUEST, "参数校验失败"),
    NOT_FOUND(1004, HttpStatus.NOT_FOUND, "资源不存在"),
    CONFLICT(1009, HttpStatus.CONFLICT, "数据已被修改或存在冲突, 请刷新后重试"),
    DUPLICATE(1010, HttpStatus.CONFLICT, "数据重复"),
    TOO_MANY_REQUESTS(1029, HttpStatus.TOO_MANY_REQUESTS, "请求过于频繁"),
    INTERNAL_ERROR(1500, HttpStatus.INTERNAL_SERVER_ERROR, "系统繁忙, 请稍后再试"),
    SERVICE_BUSY(1503, HttpStatus.SERVICE_UNAVAILABLE, "当前访问人数较多, 请稍后重试"),
    // 认证/权限
    UNAUTHORIZED(2001, HttpStatus.UNAUTHORIZED, "未登录或登录已过期"),
    BAD_CREDENTIALS(2002, HttpStatus.UNAUTHORIZED, "用户名或密码错误"),
    ACCOUNT_DISABLED(2003, HttpStatus.FORBIDDEN, "账号已被禁用"),
    FORBIDDEN(2004, HttpStatus.FORBIDDEN, "无权执行该操作"),
    ACCOUNT_LOCKED(2005, HttpStatus.FORBIDDEN, "登录失败次数过多, 请稍后再试"),
    // 基础资料
    CATEGORY_HAS_CHILDREN(3001, HttpStatus.CONFLICT, "该类目下存在子类目或材料, 无法删除"),
    ITEM_HAS_STOCK(3002, HttpStatus.CONFLICT, "该材料仍有库存或业务记录, 无法删除"),
    // 库存业务
    STOCK_INSUFFICIENT(4001, HttpStatus.CONFLICT, "库存不足"),
    QUOTA_EXCEEDED(4002, HttpStatus.CONFLICT, "超出个人月度领用限额"),
    BATCH_UNAVAILABLE(4003, HttpStatus.CONFLICT, "批次不可用(已耗尽/过期/报废)"),
    RETURN_EXCEEDED(4004, HttpStatus.CONFLICT, "归还数量超过可归还数量"),
    DOC_STATUS_INVALID(4005, HttpStatus.CONFLICT, "单据状态不允许该操作"),
    SCAN_CODE_UNKNOWN(4006, HttpStatus.NOT_FOUND, "无法识别的二维码/条码"),
    STOCKTAKE_STATUS_INVALID(4007, HttpStatus.CONFLICT, "盘点单状态不允许该操作"),
    // 报表/文件/通知
    FILE_TOO_LARGE(5001, HttpStatus.PAYLOAD_TOO_LARGE, "文件过大"),
    FILE_TYPE_NOT_ALLOWED(5002, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "不支持的文件类型"),
    EXPORT_FAILED(5003, HttpStatus.INTERNAL_SERVER_ERROR, "导出失败"),
    IMPORT_FAILED(5004, HttpStatus.BAD_REQUEST, "导入失败");

    private final int code;
    private final HttpStatus status;
    private final String defaultMessage;

    ErrorCode(int code, HttpStatus status, String defaultMessage) {
        this.code = code;
        this.status = status;
        this.defaultMessage = defaultMessage;
    }
}
