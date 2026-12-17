package com.caizhitong.module.project.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.domain.entity.Project;
import com.caizhitong.domain.entity.SysUser;
import com.caizhitong.domain.mapper.ProjectMapper;
import com.caizhitong.domain.mapper.SysUserMapper;
import com.caizhitong.module.project.dto.ProjectDtos.ProjectOption;
import com.caizhitong.module.project.dto.ProjectDtos.ProjectQuery;
import com.caizhitong.module.project.dto.ProjectDtos.ProjectReq;
import com.caizhitong.module.project.dto.ProjectDtos.ProjectVO;
import com.caizhitong.module.project.mapper.ProjectQueryMapper;
import com.caizhitong.module.system.support.SqlLike;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 项目/课程服务(经费归集口径)。列表 usedAmount 通过一次聚合查询填充。 */
@Service
@RequiredArgsConstructor
public class ProjectService {
    private final org.springframework.context.ApplicationEventPublisher refDataEvents;

    private final ProjectMapper projectMapper;
    private final ProjectQueryMapper queryMapper;
    private final SysUserMapper userMapper;

    public PageResult<ProjectVO> page(ProjectQuery q) {
        IPage<ProjectVO> p = queryMapper.page(q.toPage(), SqlLike.contains(q.getKeyword()), q.getType(), q.getEnabled());
        fillUsedAmount(p.getRecords());
        return PageResult.of(p);
    }

    public ProjectVO get(Long id) {
        ProjectVO vo = queryMapper.selectView(id);
        if (vo == null) throw BizException.notFound("项目");
        fillUsedAmount(List.of(vo));
        return vo;
    }

    public List<ProjectOption> options(String keyword) {
        var w = Wrappers.<Project>lambdaQuery()
                .select(Project::getProjectNo, Project::getName, Project::getType, Project::getCourseCode)
                .eq(Project::getEnabled, true);
        String like = SqlLike.contains(keyword);
        if (like != null) {
            w.and(x -> x.apply("project_no ILIKE {0}", like).or().apply("name ILIKE {0}", like)
                    .or().apply("course_code ILIKE {0}", like));
        }
        w.orderByDesc(Project::getId).last("LIMIT 50");
        return projectMapper.selectList(w).stream()
                .map(p -> new ProjectOption(p.getProjectNo(), p.getName(), p.getType(), p.getCourseCode())).toList();
    }

    @Transactional
    public ProjectVO create(ProjectReq req) {
        validate(req, null);
        Project p = new Project();
        apply(p, req);
        p.setEnabled(req.enabled() == null || req.enabled());
        try {
            projectMapper.insert(p);
            refDataEvents.publishEvent(new com.caizhitong.common.event.RefDataChangedEvent("PROJECT"));
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE, "项目号已存在: " + req.projectNo());
        }
        return get(p.getId());
    }

    @Transactional
    public ProjectVO update(Long id, ProjectReq req) {
        Project cur = projectMapper.selectById(id);
        if (cur == null) throw BizException.notFound("项目");
        validate(req, id);
        // 项目号是库存事务的归集键, 已有领用记录后不允许修改, 否则历史金额会"丢失"
        if (!Objects.equals(cur.getProjectNo(), req.projectNo().trim())
                && !queryMapper.usedAmounts(List.of(cur.getProjectNo())).isEmpty()) {
            throw new BizException(ErrorCode.CONFLICT, "该项目已有领用记录, 不能修改项目号");
        }
        try {
            projectMapper.update(null, Wrappers.<Project>lambdaUpdate()
                    .set(Project::getProjectNo, req.projectNo().trim())
                    .set(Project::getName, req.name().trim())
                    .set(Project::getType, req.type())
                    .set(Project::getCourseCode, blankToNull(req.courseCode()))
                    .set(Project::getOwnerId, req.ownerId())
                    .set(Project::getBudgetAmount, req.budgetAmount())
                    .set(Project::getFundCode, blankToNull(req.fundCode()))
                    .set(Project::getStartDate, req.startDate())
                    .set(Project::getEndDate, req.endDate())
                    .set(Project::getEnabled, req.enabled() == null ? cur.getEnabled() : req.enabled())
                    .eq(Project::getId, id));
            refDataEvents.publishEvent(new com.caizhitong.common.event.RefDataChangedEvent("PROJECT"));
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE, "项目号已存在: " + req.projectNo());
        }
        return get(id);
    }

    /** 逻辑删除。历史事务按项目号文本归集, 删除不影响报表。 */
    @Transactional
    public void delete(Long id) {
        if (projectMapper.selectById(id) == null) throw BizException.notFound("项目");
        projectMapper.deleteById(id);
        refDataEvents.publishEvent(new com.caizhitong.common.event.RefDataChangedEvent("PROJECT"));
    }

    private void fillUsedAmount(List<ProjectVO> list) {
        if (list.isEmpty()) return;
        Map<String, BigDecimal> used = new HashMap<>();
        queryMapper.usedAmounts(list.stream().map(ProjectVO::getProjectNo).distinct().toList())
                .forEach(u -> used.put(u.projectNo(), u.amount()));
        list.forEach(v -> v.setUsedAmount(used.getOrDefault(v.getProjectNo(), BigDecimal.ZERO)));
    }

    private void validate(ProjectReq req, Long selfId) {
        if (req.startDate() != null && req.endDate() != null && req.endDate().isBefore(req.startDate())) {
            throw BizException.badRequest("结束日期不能早于开始日期");
        }
        if (req.ownerId() != null) {
            SysUser owner = userMapper.selectById(req.ownerId());
            if (owner == null) throw BizException.notFound("负责人");
        }
        Long n = projectMapper.selectCount(Wrappers.<Project>lambdaQuery()
                .eq(Project::getProjectNo, req.projectNo().trim()).ne(selfId != null, Project::getId, selfId));
        if (n != null && n > 0) throw new BizException(ErrorCode.DUPLICATE, "项目号已存在: " + req.projectNo());
    }

    private static void apply(Project p, ProjectReq req) {
        p.setProjectNo(req.projectNo().trim());
        p.setName(req.name().trim());
        p.setType(req.type());
        p.setCourseCode(blankToNull(req.courseCode()));
        p.setOwnerId(req.ownerId());
        p.setBudgetAmount(req.budgetAmount());
        p.setFundCode(blankToNull(req.fundCode()));
        p.setStartDate(req.startDate());
        p.setEndDate(req.endDate());
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
