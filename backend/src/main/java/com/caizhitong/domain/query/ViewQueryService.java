package com.caizhitong.domain.query;

import com.caizhitong.common.exception.BizException;
import com.caizhitong.domain.vo.BatchVO;
import com.caizhitong.domain.vo.ItemVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 共享读模型门面: 各模块需要 ItemVO / BatchVO 时统一调用, 保证字段口径一致。 */
@Service
@RequiredArgsConstructor
public class ViewQueryService {
    private final ViewQueryMapper mapper;

    public ItemVO item(Long id) {
        List<ItemVO> l = mapper.selectItemViews(List.of(id));
        if (l.isEmpty()) throw BizException.notFound("材料");
        return l.getFirst();
    }

    public Map<Long, ItemVO> items(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        return mapper.selectItemViews(ids).stream()
                .collect(Collectors.toMap(ItemVO::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    public BatchVO batch(Long id) {
        List<BatchVO> l = mapper.selectBatchViews(List.of(id));
        if (l.isEmpty()) throw BizException.notFound("批次");
        return l.getFirst();
    }

    public Map<Long, BatchVO> batches(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        return mapper.selectBatchViews(ids).stream()
                .collect(Collectors.toMap(BatchVO::getId, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    public List<BatchVO> availableBatches(Long itemId) {
        return mapper.selectAvailableBatches(itemId);
    }
}
