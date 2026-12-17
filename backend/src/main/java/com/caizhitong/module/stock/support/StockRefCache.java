package com.caizhitong.module.stock.support;

import com.caizhitong.common.util.DocNoGenerator;
import com.caizhitong.domain.entity.Project;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Optional;

/**
 * 库存业务高频读取的基础资料短时缓存(项目、学期)。
 * <p>
 * 每次领用预检/提交都要校验项目号与学期, 这些数据量极小且很少变更, 但每次请求都查库会白白占用连接与往返。
 * 采用 10 秒写后过期的本地缓存: 项目停用/新学期生效最多延迟 10 秒, 对业务可接受; 不缓存"不存在"的结果,
 * 新建项目立即可用。单实例内存缓存, 多实例部署时各自独立过期, 无一致性风险(仅读校验, 不参与记账)。
 */
@Component
public class StockRefCache {
    private static final Duration TTL = Duration.ofSeconds(10);

    private final StockRefMapper refMapper;
    private final LoadingCache<String, Optional<Project>> projects;
    private final LoadingCache<String, Boolean> semesterExists;
    private final LoadingCache<LocalDate, Optional<String>> currentSemester;

    public StockRefCache(StockRefMapper refMapper) {
        this.refMapper = refMapper;
        this.projects = Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(2000)
                .build(no -> Optional.ofNullable(refMapper.selectProject(no)));
        this.semesterExists = Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(200)
                .build(refMapper::semesterExists);
        this.currentSemester = Caffeine.newBuilder().expireAfterWrite(TTL).maximumSize(4)
                .build(d -> Optional.ofNullable(refMapper.selectCurrentSemesterCode(d)));
    }

    /** 按项目号查项目(未删除), 不存在返回 null。不存在的结果不缓存。 */
    public Project project(String projectNo) {
        Optional<Project> p = projects.get(projectNo);
        if (p.isEmpty()) {
            projects.invalidate(projectNo);
            return null;
        }
        return p.get();
    }

    public boolean semesterExists(String code) {
        boolean ok = semesterExists.get(code);
        if (!ok) semesterExists.invalidate(code);
        return ok;
    }

    /** 当前学期编码(可能为 null)。 */
    public String currentSemesterCode() {
        return currentSemester.get(LocalDate.now(DocNoGenerator.ZONE)).orElse(null);
    }

    /** 项目/学期变更(事务提交后)立即失效, 使停用、切换当前学期等操作即时生效。 */
    @org.springframework.transaction.event.TransactionalEventListener(fallbackExecution = true)
    public void onRefDataChanged(com.caizhitong.common.event.RefDataChangedEvent e) {
        invalidateAll();
    }

    /** 主动失效全部缓存。 */
    public void invalidateAll() {
        projects.invalidateAll();
        semesterExists.invalidateAll();
        currentSemester.invalidateAll();
    }
}
