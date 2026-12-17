package com.caizhitong.module.catalog.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.config.JsonbTypeHandler;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.common.util.DocNoGenerator;
import com.caizhitong.domain.entity.MaterialItem;
import com.caizhitong.domain.entity.Supplier;
import com.caizhitong.domain.mapper.MaterialItemMapper;
import com.caizhitong.domain.mapper.SupplierMapper;
import com.caizhitong.domain.query.ViewQueryService;
import com.caizhitong.domain.vo.ItemVO;
import com.caizhitong.module.catalog.dto.CategoryDtos.CategoryNode;
import com.caizhitong.module.catalog.dto.ItemDtos.ItemDetailVO;
import com.caizhitong.module.catalog.dto.ItemDtos.ItemQuery;
import com.caizhitong.module.catalog.dto.ItemDtos.ItemReq;
import com.caizhitong.module.catalog.mapper.ItemQueryMapper;
import com.caizhitong.module.system.support.SqlLike;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * 材料服务。分页直接映射 ItemVO(单条 SQL, 列口径复用 ViewQueryMapper), 写操作后使类目树缓存失效(itemCount 变化)。
 * total_stock 由库存模块在事务内维护, 本服务从不写入该列。
 */
@Service
@RequiredArgsConstructor
public class ItemService {
    private final MaterialItemMapper itemMapper;
    private final SupplierMapper supplierMapper;
    private final ItemQueryMapper itemQueryMapper;
    private final ViewQueryService viewQueryService;
    private final CategoryService categoryService;
    private final DocNoGenerator docNoGenerator;

    // ------------------------------------------------------------------ 查询

    public PageResult<ItemVO> page(ItemQuery q) {
        String pathPrefix = null;
        if (q.getCategoryId() != null) {
            CategoryNode c = categoryService.snapshot().find(q.getCategoryId()).orElse(null);
            if (c == null) {
                // 类目不存在: 返回空页而非报错, 便于前端缓存的旧类目 ID 平滑降级
                return PageResult.of(java.util.List.of(), 0, q.getPage(), q.getSize());
            }
            pathPrefix = SqlLike.startsWith(c.getPath());
        }
        var page = itemQueryMapper.page(q.toPage(), pathPrefix, SqlLike.contains(q.getKeyword()),
                Boolean.TRUE.equals(q.getLowStock()), q.getEnabled());
        return PageResult.of(page);
    }

    public ItemDetailVO detail(Long id) {
        ItemVO vo = viewQueryService.item(id);
        return ItemDetailVO.of(vo, itemQueryMapper.batchesOfItem(id));
    }

    /** 取材料编码(二维码用)。 */
    public String codeOf(Long id) {
        MaterialItem i = itemMapper.selectOne(Wrappers.<MaterialItem>lambdaQuery()
                .select(MaterialItem::getId, MaterialItem::getCode).eq(MaterialItem::getId, id));
        if (i == null) throw BizException.notFound("材料");
        return i.getCode();
    }

    // ------------------------------------------------------------------ 写

    @Transactional
    public ItemVO create(ItemReq req) {
        validateRefs(req);
        String code = blankToNull(req.code());
        if (code == null) {
            code = docNoGenerator.itemCode();
        } else {
            ensureCodeFree(code, null);
        }
        MaterialItem i = new MaterialItem();
        apply(i, req);
        i.setCode(code);
        i.setTotalStock(BigDecimal.ZERO);
        i.setHazardous(Boolean.TRUE.equals(req.hazardous()));
        i.setEnabled(req.enabled() == null || req.enabled());
        i.setExt(req.ext() == null || req.ext().isNull() ? JsonbTypeHandler.MAPPER.createObjectNode() : req.ext());
        i.setVersion(0);
        try {
            itemMapper.insert(i);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE, "物料编码已存在: " + code);
        }
        categoryService.evictCache();
        return viewQueryService.item(i.getId());
    }

    @Transactional
    public ItemVO update(Long id, ItemReq req) {
        MaterialItem cur = itemMapper.selectById(id);
        if (cur == null) throw BizException.notFound("材料");
        validateRefs(req);
        String code = blankToNull(req.code());
        if (code != null && !code.equals(cur.getCode())) {
            // 编码印在已打印的二维码标签上, 已有库存记录后禁止修改
            if (itemQueryMapper.hasStockRecords(id)) {
                throw new BizException(ErrorCode.CONFLICT, "该材料已有库存记录, 不能修改物料编码");
            }
            ensureCodeFree(code, id);
        }
        JsonNode ext = req.ext() == null ? cur.getExt() : req.ext();
        // 显式列出可修改的列: 永不写 total_stock, 避免覆盖库存模块的并发更新
        var w = Wrappers.<MaterialItem>lambdaUpdate()
                .set(MaterialItem::getCategoryId, req.categoryId())
                .set(MaterialItem::getCode, code == null ? cur.getCode() : code)
                .set(MaterialItem::getName, req.name().trim())
                .set(MaterialItem::getBrand, blankToNull(req.brand()))
                .set(MaterialItem::getModel, blankToNull(req.model()))
                .set(MaterialItem::getSpec, blankToNull(req.spec()))
                .set(MaterialItem::getUnit, req.unit().trim())
                .set(MaterialItem::getUnitPrice, req.unitPrice())
                .set(MaterialItem::getSafeStock, req.safeStock())
                .set(MaterialItem::getLocation, blankToNull(req.location()))
                .set(MaterialItem::getSupplierId, req.supplierId())
                .set(MaterialItem::getImageFileId, req.imageFileId())
                .set(MaterialItem::getManualFileId, req.manualFileId())
                .set(MaterialItem::getHazardous, req.hazardous() == null ? cur.getHazardous() : req.hazardous())
                .set(MaterialItem::getEnabled, req.enabled() == null ? cur.getEnabled() : req.enabled())
                .set(MaterialItem::getExt, ext == null ? JsonbTypeHandler.MAPPER.createObjectNode() : ext,
                        "typeHandler=com.caizhitong.common.config.JsonbTypeHandler")
                .setSql("version = version + 1")
                .eq(MaterialItem::getId, id);
        try {
            itemMapper.update(null, w);
        } catch (DuplicateKeyException e) {
            throw new BizException(ErrorCode.DUPLICATE, "物料编码已存在: " + code);
        }
        if (!Objects.equals(cur.getCategoryId(), req.categoryId())) {
            categoryService.evictCache();
        }
        return viewQueryService.item(id);
    }

    @Transactional
    public void delete(Long id) {
        MaterialItem cur = itemMapper.selectById(id);
        if (cur == null) throw BizException.notFound("材料");
        if ((cur.getTotalStock() != null && cur.getTotalStock().signum() > 0) || itemQueryMapper.hasStockRecords(id)) {
            throw new BizException(ErrorCode.ITEM_HAS_STOCK);
        }
        itemMapper.deleteById(id);
        categoryService.evictCache();
    }

    // ------------------------------------------------------------------ 内部

    private void validateRefs(ItemReq req) {
        if (categoryService.snapshot().find(req.categoryId()).isEmpty()) {
            throw BizException.notFound("类目");
        }
        if (req.supplierId() != null && supplierMapper.selectCount(
                Wrappers.<Supplier>lambdaQuery().eq(Supplier::getId, req.supplierId())) == 0) {
            throw BizException.notFound("供应商");
        }
        if (req.ext() != null && !req.ext().isNull() && !req.ext().isObject()) {
            throw BizException.badRequest("ext 必须是 JSON 对象");
        }
    }

    private void ensureCodeFree(String code, Long selfId) {
        Long n = itemMapper.selectCount(Wrappers.<MaterialItem>lambdaQuery()
                .eq(MaterialItem::getCode, code).ne(selfId != null, MaterialItem::getId, selfId));
        if (n != null && n > 0) throw new BizException(ErrorCode.DUPLICATE, "物料编码已存在: " + code);
    }

    private static void apply(MaterialItem i, ItemReq req) {
        i.setCategoryId(req.categoryId());
        i.setName(req.name().trim());
        i.setBrand(blankToNull(req.brand()));
        i.setModel(blankToNull(req.model()));
        i.setSpec(blankToNull(req.spec()));
        i.setUnit(req.unit().trim());
        i.setUnitPrice(req.unitPrice());
        i.setSafeStock(req.safeStock());
        i.setLocation(blankToNull(req.location()));
        i.setSupplierId(req.supplierId());
        i.setImageFileId(req.imageFileId());
        i.setManualFileId(req.manualFileId());
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
