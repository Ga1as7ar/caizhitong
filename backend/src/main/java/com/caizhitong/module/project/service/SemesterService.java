package com.caizhitong.module.project.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.common.util.DocNoGenerator;
import com.caizhitong.domain.entity.Semester;
import com.caizhitong.domain.mapper.SemesterMapper;
import com.caizhitong.module.project.dto.ProjectDtos.SemesterReq;
import com.caizhitong.module.project.dto.ProjectDtos.SemesterVO;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

/** 学期服务。同一时刻至多一个 is_current 学期(设为当前时自动取消其它学期)。 */
@Service
@RequiredArgsConstructor
public class SemesterService {
    private final org.springframework.context.ApplicationEventPublisher refDataEvents;

    private final SemesterMapper semesterMapper;
    private final JdbcTemplate jdbc;

    public List<SemesterVO> list() {
        return semesterMapper.selectList(Wrappers.<Semester>lambdaQuery()
                .orderByDesc(Semester::getStartDate).orderByDesc(Semester::getId)).stream().map(SemesterService::vo).toList();
    }

    /** 当前学期: 优先 is_current; 否则今天落入的区间; 都没有返回 404。 */
    public SemesterVO current() {
        Semester s = semesterMapper.selectOne(Wrappers.<Semester>lambdaQuery()
                .eq(Semester::getIsCurrent, true).orderByDesc(Semester::getStartDate).last("LIMIT 1"));
        if (s == null) {
            LocalDate today = LocalDate.now(DocNoGenerator.ZONE);
            s = semesterMapper.selectOne(Wrappers.<Semester>lambdaQuery()
                    .le(Semester::getStartDate, today).ge(Semester::getEndDate, today)
                    .orderByDesc(Semester::getStartDate).last("LIMIT 1"));
        }
        if (s == null) throw BizException.notFound("当前学期");
        return vo(s);
    }

    @Transactional
    public SemesterVO create(SemesterReq req) {
        validate(req);
        Semester s = new Semester();
        s.setCode(req.code().trim());
        s.setName(req.name().trim());
        s.setStartDate(req.startDate());
        s.setEndDate(req.endDate());
        s.setIsCurrent(Boolean.TRUE.equals(req.isCurrent()));
        if (s.getIsCurrent()) clearCurrent(null);
        try {
            semesterMapper.insert(s);
            refDataEvents.publishEvent(new com.caizhitong.common.event.RefDataChangedEvent("SEMESTER"));
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE, "学期编码已存在: " + req.code());
        }
        return vo(semesterMapper.selectById(s.getId()));
    }

    @Transactional
    public SemesterVO update(Long id, SemesterReq req) {
        Semester cur = semesterMapper.selectById(id);
        if (cur == null) throw BizException.notFound("学期");
        validate(req);
        boolean current = req.isCurrent() == null ? Boolean.TRUE.equals(cur.getIsCurrent()) : req.isCurrent();
        if (current) clearCurrent(id);
        try {
            semesterMapper.update(null, Wrappers.<Semester>lambdaUpdate()
                    .set(Semester::getCode, req.code().trim())
                    .set(Semester::getName, req.name().trim())
                    .set(Semester::getStartDate, req.startDate())
                    .set(Semester::getEndDate, req.endDate())
                    .set(Semester::getIsCurrent, current)
                    .eq(Semester::getId, id));
            refDataEvents.publishEvent(new com.caizhitong.common.event.RefDataChangedEvent("SEMESTER"));
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE, "学期编码已存在: " + req.code());
        }
        return vo(semesterMapper.selectById(id));
    }

    @Transactional
    public void delete(Long id) {
        Semester cur = semesterMapper.selectById(id);
        if (cur == null) throw BizException.notFound("学期");
        Boolean used = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM stock_transaction WHERE semester_code = ?)", Boolean.class, cur.getCode());
        if (Boolean.TRUE.equals(used)) {
            throw new BizException(ErrorCode.CONFLICT, "该学期已有领用记录, 不能删除");
        }
        semesterMapper.deleteById(id);
        refDataEvents.publishEvent(new com.caizhitong.common.event.RefDataChangedEvent("SEMESTER"));
    }

    private void clearCurrent(Long exceptId) {
        semesterMapper.update(null, Wrappers.<Semester>lambdaUpdate()
                .set(Semester::getIsCurrent, false).eq(Semester::getIsCurrent, true)
                .ne(exceptId != null, Semester::getId, exceptId));
        refDataEvents.publishEvent(new com.caizhitong.common.event.RefDataChangedEvent("SEMESTER"));
    }

    private static void validate(SemesterReq req) {
        if (req.endDate().isBefore(req.startDate())) {
            throw BizException.badRequest("结束日期不能早于开始日期");
        }
    }

    private static SemesterVO vo(Semester s) {
        return new SemesterVO(s.getId(), s.getCode(), s.getName(), s.getStartDate(), s.getEndDate(),
                Boolean.TRUE.equals(s.getIsCurrent()));
    }
}
