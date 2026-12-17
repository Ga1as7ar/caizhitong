package com.caizhitong.module.catalog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.domain.entity.MaterialCategory;
import com.caizhitong.domain.entity.MaterialItem;
import com.caizhitong.domain.mapper.MaterialCategoryMapper;
import com.caizhitong.domain.mapper.MaterialItemMapper;
import com.caizhitong.module.catalog.dto.CategoryDtos.CategoryNode;
import com.caizhitong.module.catalog.dto.CategoryDtos.CategoryReq;
import com.caizhitong.module.catalog.dto.CategoryDtos.CategoryVO;
import com.caizhitong.module.catalog.mapper.CategoryTreeMapper;
import com.caizhitong.module.catalog.mapper.CategoryTreeMapper.CategoryCount;
import com.caizhitong.module.catalog.mapper.CategoryTreeMapper.CategoryRow;
import com.caizhitong.module.system.support.AfterCommit;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 类目树服务。
 * <ul>
 *   <li>读: 一次查询全部类目 + 一次 GROUP BY 统计材料数, 内存组装为树并整体缓存(Caffeine 单条目),
 *       类目或材料写操作后失效; 另设 10 分钟过期兜底(防止其它进程直接改库导致长期不一致)。</li>
 *   <li>写: 维护物化路径 path(根 /{id}/, 子 {parentPath}{id}/)与 level; 移动时一条 UPDATE 批量改写子树。
 *       结构性写操作在事务级 advisory lock 下串行执行, 防止并发移动产生环。</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class CategoryService {
    /** 类目最大层级(path 列长度 512, 足够容纳)。 */
    public static final int MAX_LEVEL = 8;
    private static final String CACHE_KEY = "tree";
    /** 类目树结构修改的全局锁 key。 */
    private static final long TREE_LOCK_KEY = 0x43_5A_54_43_41_54L; // "CZTCAT"

    private final MaterialCategoryMapper categoryMapper;
    private final MaterialItemMapper itemMapper;
    private final CategoryTreeMapper treeMapper;
    private final JdbcTemplate jdbc;

    private final LoadingCache<String, CategoryTree> cache = Caffeine.newBuilder()
            .maximumSize(1)
            .expireAfterWrite(Duration.ofMinutes(10))
            .build(k -> buildTree());

    /** 不可变的类目树快照。 */
    public record CategoryTree(List<CategoryNode> roots, Map<Long, CategoryNode> byId) {
        public Optional<CategoryNode> find(Long id) {
            return Optional.ofNullable(id == null ? null : byId.get(id));
        }
    }

    // ------------------------------------------------------------------ 读

    public List<CategoryNode> tree() {
        return snapshot().roots();
    }

    public CategoryTree snapshot() {
        return cache.get(CACHE_KEY);
    }

    public CategoryVO get(Long id) {
        return CategoryVO.of(snapshot().find(id).orElseThrow(() -> BizException.notFound("类目")));
    }

    /** 使树缓存失效(类目/材料增删改后调用; 事务内调用会在提交后再失效一次)。 */
    public void evictCache() {
        AfterCommit.run(cache::invalidateAll);
    }

    private CategoryTree buildTree() {
        List<CategoryRow> rows = treeMapper.selectAllRows();
        Map<Long, CategoryNode> byId = new LinkedHashMap<>(rows.size() * 2);
        for (CategoryRow r : rows) {
            byId.put(r.id(), new CategoryNode(r.id(), r.parentId(), r.name(), r.code(), r.level(), r.unit(),
                    r.safeStock(), r.sort(), r.path(), r.createdAt(), r.updatedAt()));
        }
        // rows 已按 level, sort, id 排序, 依序挂到父节点即可保证兄弟节点有序
        List<CategoryNode> roots = new java.util.ArrayList<>();
        for (CategoryNode n : byId.values()) {
            CategoryNode parent = n.getParentId() == null || n.getParentId() == 0 ? null : byId.get(n.getParentId());
            if (parent == null) roots.add(n);
            else parent.getChildren().add(n);
        }
        Map<Long, Long> direct = new HashMap<>();
        for (CategoryCount c : treeMapper.countItemsByCategory()) direct.put(c.categoryId(), c.cnt());
        for (CategoryNode root : roots) accumulate(root, direct, null);
        return new CategoryTree(Collections.unmodifiableList(roots), Collections.unmodifiableMap(byId));
    }

    /** 后序遍历: itemCount 汇总子树, 同时计算名称路径。 */
    private static long accumulate(CategoryNode n, Map<Long, Long> direct, String parentFullName) {
        CategoryNode.fullName(n, parentFullName == null ? n.getName() : parentFullName + "/" + n.getName());
        long total = direct.getOrDefault(n.getId(), 0L);
        for (CategoryNode c : n.getChildren()) total += accumulate(c, direct, n.getFullName());
        CategoryNode.accumulate(n, total);
        return total;
    }

    // ------------------------------------------------------------------ 写

    @Transactional
    public CategoryVO create(CategoryReq req) {
        lockTree();
        MaterialCategory parent = loadParent(req.parentId());
        int level = parent == null ? 1 : parent.getLevel() + 1;
        if (level > MAX_LEVEL) throw BizException.badRequest("类目层级不能超过 " + MAX_LEVEL + " 级");
        checkUnique(req, req.parentId(), null);
        MaterialCategory c = new MaterialCategory();
        c.setParentId(req.parentId());
        c.setName(req.name().trim());
        c.setCode(blankToNull(req.code()));
        c.setLevel(level);
        c.setPath("/");
        c.setUnit(blankToNull(req.unit()));
        c.setSafeStock(req.safeStock());
        c.setSort(req.sort() == null ? 0 : req.sort());
        categoryMapper.insert(c);
        String path = (parent == null ? "/" : parent.getPath()) + c.getId() + "/";
        categoryMapper.update(null, Wrappers.<MaterialCategory>lambdaUpdate()
                .set(MaterialCategory::getPath, path).eq(MaterialCategory::getId, c.getId()));
        evictCache();
        return CategoryVO.of(buildTree().byId().get(c.getId()));
    }

    @Transactional
    public CategoryVO update(Long id, CategoryReq req) {
        lockTree();
        MaterialCategory cur = categoryMapper.selectById(id);
        if (cur == null) throw BizException.notFound("类目");
        Long newParentId = req.parentId();
        checkUnique(req, newParentId, id);
        if (!Objects.equals(newParentId, cur.getParentId())) {
            move(cur, newParentId);
        }
        categoryMapper.update(null, Wrappers.<MaterialCategory>lambdaUpdate()
                .set(MaterialCategory::getName, req.name().trim())
                .set(MaterialCategory::getCode, blankToNull(req.code()))
                .set(MaterialCategory::getUnit, blankToNull(req.unit()))
                .set(MaterialCategory::getSafeStock, req.safeStock())
                .set(MaterialCategory::getSort, req.sort() == null ? cur.getSort() : req.sort())
                .eq(MaterialCategory::getId, id));
        evictCache();
        return CategoryVO.of(buildTree().byId().get(id));
    }

    /** 移动子树: 禁止移到自身或其子孙下; 一条 SQL 批量更新子树 path 与 level。 */
    private void move(MaterialCategory cur, Long newParentId) {
        if (Objects.equals(newParentId, cur.getId())) {
            throw BizException.badRequest("不能将类目移动到自身下");
        }
        MaterialCategory parent = loadParent(newParentId);
        if (parent != null && parent.getPath().startsWith(cur.getPath())) {
            throw BizException.badRequest("不能将类目移动到其子类目下");
        }
        String newPrefix = (parent == null ? "/" : parent.getPath()) + cur.getId() + "/";
        int newLevel = parent == null ? 1 : parent.getLevel() + 1;
        int delta = newLevel - cur.getLevel();
        int deepest = treeMapper.maxLevelUnder(cur.getPath());
        if (deepest + delta > MAX_LEVEL) {
            throw BizException.badRequest("移动后类目层级将超过 " + MAX_LEVEL + " 级");
        }
        treeMapper.moveSubtree(cur.getPath(), newPrefix, delta);
        categoryMapper.update(null, Wrappers.<MaterialCategory>lambdaUpdate()
                .set(MaterialCategory::getParentId, newParentId).eq(MaterialCategory::getId, cur.getId()));
    }

    @Transactional
    public void delete(Long id) {
        lockTree();
        MaterialCategory cur = categoryMapper.selectById(id);
        if (cur == null) throw BizException.notFound("类目");
        Long children = categoryMapper.selectCount(Wrappers.<MaterialCategory>lambdaQuery()
                .eq(MaterialCategory::getParentId, id));
        if (children != null && children > 0) {
            throw new BizException(ErrorCode.CATEGORY_HAS_CHILDREN, "该类目下存在 " + children + " 个子类目, 无法删除");
        }
        Long items = itemMapper.selectCount(Wrappers.<MaterialItem>lambdaQuery().eq(MaterialItem::getCategoryId, id));
        if (items != null && items > 0) {
            throw new BizException(ErrorCode.CATEGORY_HAS_CHILDREN, "该类目下存在 " + items + " 种材料, 无法删除");
        }
        categoryMapper.deleteById(id);
        evictCache();
    }

    // ------------------------------------------------------------------ 内部

    private void lockTree() {
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(?)::text", String.class, TREE_LOCK_KEY);
    }

    private MaterialCategory loadParent(Long parentId) {
        if (parentId == null || parentId == 0) return null;
        MaterialCategory p = categoryMapper.selectById(parentId);
        if (p == null) throw BizException.notFound("上级类目");
        return p;
    }

    /** 同一父类目下名称唯一; 编码全局唯一(导入时按编码定位类目)。 */
    private void checkUnique(CategoryReq req, Long parentId, Long selfId) {
        Long sameName = categoryMapper.selectCount(Wrappers.<MaterialCategory>lambdaQuery()
                .eq(MaterialCategory::getParentId, parentId)
                .eq(MaterialCategory::getName, req.name().trim())
                .ne(selfId != null, MaterialCategory::getId, selfId));
        if (sameName != null && sameName > 0) {
            throw new BizException(ErrorCode.DUPLICATE, "同级下已存在同名类目: " + req.name().trim());
        }
        String code = blankToNull(req.code());
        if (code != null) {
            Long sameCode = categoryMapper.selectCount(Wrappers.<MaterialCategory>lambdaQuery()
                    .eq(MaterialCategory::getCode, code).ne(selfId != null, MaterialCategory::getId, selfId));
            if (sameCode != null && sameCode > 0) {
                throw new BizException(ErrorCode.DUPLICATE, "类目编码已存在: " + code);
            }
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
