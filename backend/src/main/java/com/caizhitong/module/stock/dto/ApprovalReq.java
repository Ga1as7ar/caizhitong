package com.caizhitong.module.stock.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

/** 审批通过/驳回请求体 {comment}。驳回时 comment 必填(在 Service 校验)。 */
@Data
public class ApprovalReq {
    @Size(max = 256)
    private String comment;
}
