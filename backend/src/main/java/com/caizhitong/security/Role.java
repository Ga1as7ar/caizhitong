package com.caizhitong.security;

/**
 * 系统角色。权限层级(由低到高): GUEST < STUDENT < LAB_ADMIN/TEACHER/PURCHASER < ADMIN。
 * Spring Security authority 名称为 "ROLE_" + name()。
 */
public enum Role {
    /** 游客: 只读浏览材料目录与库存 */
    GUEST("游客"),
    /** 学生: 扫码领用、归还、查看/导出个人明细 */
    STUDENT("学生"),
    /** 实验员: 入库、盘点、报废、打印标签、审核归还 */
    LAB_ADMIN("实验员"),
    /** 教师/PI: 仪表盘、审批大额领用、导出课程报表 */
    TEACHER("教师/PI"),
    /** 采购员: 处理预警、生成采购计划、上传合同、入库 */
    PURCHASER("采购员"),
    /** 系统管理员: 全部权限 */
    ADMIN("系统管理员");

    private final String label;

    Role(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public String authority() {
        return "ROLE_" + name();
    }
}
