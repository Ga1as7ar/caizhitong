package com.caizhitong.module.catalog.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** 类目树专用 SQL: 全量加载、按类目计数、子树批量移动。 */
@Mapper
public interface CategoryTreeMapper {

    /** 类目行(全量加载用)。 */
    record CategoryRow(Long id, Long parentId, String name, String code, Integer level, String path, String unit,
                       BigDecimal safeStock, Integer sort, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
    }

    record CategoryCount(Long categoryId, Long cnt) {
    }

    @Select("""
            SELECT id, parent_id, name, code, level, path, unit, safe_stock, sort, created_at, updated_at
            FROM material_category WHERE deleted = 0
            ORDER BY level, sort, id
            """)
    List<CategoryRow> selectAllRows();

    /** 每个类目直接挂载的材料数(一次 GROUP BY)。 */
    @Select("SELECT category_id, count(*) AS cnt FROM material_item WHERE deleted = 0 GROUP BY category_id")
    List<CategoryCount> countItemsByCategory();

    /**
     * 子树移动: 将 path 以 oldPrefix 开头的所有类目(含自身)的 path 前缀替换为 newPrefix, level 统一加 levelDelta。
     * 使用 overlay 只替换开头部分, 避免 replace 误伤路径中间的相同片段。
     */
    @Update("""
            UPDATE material_category
            SET path = overlay(path placing #{newPrefix} from 1 for char_length(#{oldPrefix})),
                level = level + #{levelDelta},
                updated_at = now()
            WHERE path LIKE #{oldPrefix} || '%'
            """)
    int moveSubtree(@Param("oldPrefix") String oldPrefix, @Param("newPrefix") String newPrefix,
                    @Param("levelDelta") int levelDelta);

    /** 子树内最大层级(用于移动时的深度上限校验)。 */
    @Select("SELECT COALESCE(max(level), 0) FROM material_category WHERE deleted = 0 AND path LIKE #{prefix} || '%'")
    int maxLevelUnder(@Param("prefix") String prefix);
}
