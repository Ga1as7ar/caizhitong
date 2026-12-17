package com.caizhitong.module.project.mapper;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.caizhitong.module.project.dto.ProjectDtos.ProjectVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;

/** 项目查询: 分页 + 一次聚合计算已领用金额(无 N+1)。 */
@Mapper
public interface ProjectQueryMapper {

    @Select("""
            <script>
            SELECT p.id, p.project_no, p.name, p.type, p.course_code, p.owner_id, u.name AS owner_name,
                   p.budget_amount, p.fund_code, p.start_date, p.end_date, p.enabled
            FROM project p LEFT JOIN sys_user u ON u.id = p.owner_id
            WHERE p.deleted = 0
            <if test="kw != null">
              AND (p.project_no ILIKE #{kw} OR p.name ILIKE #{kw} OR p.course_code ILIKE #{kw} OR p.fund_code ILIKE #{kw})
            </if>
            <if test="type != null"> AND p.type = #{type} </if>
            <if test="enabled != null"> AND p.enabled = #{enabled} </if>
            ORDER BY p.id DESC
            </script>
            """)
    IPage<ProjectVO> page(IPage<ProjectVO> page, @Param("kw") String keyword, @Param("type") String type,
                          @Param("enabled") Boolean enabled);

    @Select("""
            SELECT p.id, p.project_no, p.name, p.type, p.course_code, p.owner_id, u.name AS owner_name,
                   p.budget_amount, p.fund_code, p.start_date, p.end_date, p.enabled
            FROM project p LEFT JOIN sys_user u ON u.id = p.owner_id
            WHERE p.deleted = 0 AND p.id = #{id}
            """)
    ProjectVO selectView(@Param("id") Long id);

    record UsedAmount(String projectNo, BigDecimal amount) {
    }

    /**
     * 按项目号读取已领用金额 = OUT 金额 − RETURN 金额。
     * 数据来自触发器追加、定期合并的增量表 project_usage(见 V23 迁移与 ProjectUsageCompactor, 口径: RETURN 以 ref_txn_id 回溯原 OUT 事务的
     * 项目号为准, 原单缺失时退回 RETURN 自身的 project_no), 每个项目仅 1 行汇总 + 最近一个合并周期内的少量增量, 不随流水量增长。
     * 只返回有过领用/归还的项目。
     */
    @Select("""
            <script>
            SELECT project_no, SUM(out_amount) - SUM(return_amount) AS amount
              FROM project_usage
             WHERE project_no IN
               <foreach collection="nos" item="no" open="(" separator="," close=")">#{no}</foreach>
             GROUP BY project_no
            </script>
            """)
    List<UsedAmount> usedAmounts(@Param("nos") Collection<String> projectNos);
}
