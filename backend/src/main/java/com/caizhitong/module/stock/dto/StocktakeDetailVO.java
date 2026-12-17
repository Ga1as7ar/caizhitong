package com.caizhitong.module.stock.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

@Data
@EqualsAndHashCode(callSuper = true)
public class StocktakeDetailVO extends StocktakeVO {
    private List<StocktakeLineVO> lines;
}
