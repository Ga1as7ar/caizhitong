package com.caizhitong.module.catalog.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.caizhitong.common.api.PageResult;
import com.caizhitong.common.exception.BizException;
import com.caizhitong.common.exception.ErrorCode;
import com.caizhitong.domain.entity.Supplier;
import com.caizhitong.domain.mapper.SupplierMapper;
import com.caizhitong.module.catalog.dto.SupplierDtos.SupplierOption;
import com.caizhitong.module.catalog.dto.SupplierDtos.SupplierQuery;
import com.caizhitong.module.catalog.dto.SupplierDtos.SupplierReq;
import com.caizhitong.module.catalog.dto.SupplierDtos.SupplierVO;
import com.caizhitong.module.system.support.SqlLike;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 供应商服务。删除为逻辑删除, 历史批次/单据中的供应商引用保持有效。 */
@Service
@RequiredArgsConstructor
public class SupplierService {
    private final SupplierMapper supplierMapper;

    public PageResult<SupplierVO> page(SupplierQuery q) {
        LambdaQueryWrapper<Supplier> w = Wrappers.lambdaQuery();
        String like = SqlLike.contains(q.getKeyword());
        if (like != null) {
            w.and(x -> x.apply("name ILIKE {0}", like).or().apply("contact ILIKE {0}", like)
                    .or().apply("phone ILIKE {0}", like));
        }
        w.orderByDesc(Supplier::getId);
        return PageResult.of(supplierMapper.selectPage(q.toPage(), w), SupplierVO::from);
    }

    public List<SupplierOption> options() {
        return supplierMapper.selectList(Wrappers.<Supplier>lambdaQuery()
                        .select(Supplier::getId, Supplier::getName).orderByAsc(Supplier::getName))
                .stream().map(s -> new SupplierOption(s.getId(), s.getName())).toList();
    }

    public SupplierVO get(Long id) {
        return SupplierVO.from(load(id));
    }

    @Transactional
    public SupplierVO create(SupplierReq req) {
        ensureNameFree(req.name(), null);
        Supplier s = new Supplier();
        apply(s, req);
        supplierMapper.insert(s);
        return SupplierVO.from(supplierMapper.selectById(s.getId()));
    }

    @Transactional
    public SupplierVO update(Long id, SupplierReq req) {
        load(id);
        ensureNameFree(req.name(), id);
        supplierMapper.update(null, Wrappers.<Supplier>lambdaUpdate()
                .set(Supplier::getName, req.name().trim())
                .set(Supplier::getContact, blankToNull(req.contact()))
                .set(Supplier::getPhone, blankToNull(req.phone()))
                .set(Supplier::getEmail, blankToNull(req.email()))
                .set(Supplier::getAddress, blankToNull(req.address()))
                .set(Supplier::getRemark, blankToNull(req.remark()))
                .eq(Supplier::getId, id));
        return SupplierVO.from(supplierMapper.selectById(id));
    }

    @Transactional
    public void delete(Long id) {
        load(id);
        supplierMapper.deleteById(id);
    }

    private Supplier load(Long id) {
        Supplier s = supplierMapper.selectById(id);
        if (s == null) throw BizException.notFound("供应商");
        return s;
    }

    private void ensureNameFree(String name, Long selfId) {
        Long n = supplierMapper.selectCount(Wrappers.<Supplier>lambdaQuery()
                .eq(Supplier::getName, name.trim()).ne(selfId != null, Supplier::getId, selfId));
        if (n != null && n > 0) throw new BizException(ErrorCode.DUPLICATE, "供应商名称已存在: " + name.trim());
    }

    private static void apply(Supplier s, SupplierReq req) {
        s.setName(req.name().trim());
        s.setContact(blankToNull(req.contact()));
        s.setPhone(blankToNull(req.phone()));
        s.setEmail(blankToNull(req.email()));
        s.setAddress(blankToNull(req.address()));
        s.setRemark(blankToNull(req.remark()));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
