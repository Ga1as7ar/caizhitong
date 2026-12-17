package com.caizhitong.domain.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.caizhitong.domain.entity.StockTransaction;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface StockTransactionMapper extends BaseMapper<StockTransaction> {
}
