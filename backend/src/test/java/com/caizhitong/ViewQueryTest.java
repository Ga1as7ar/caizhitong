package com.caizhitong;

import com.caizhitong.domain.query.ViewQueryService;
import com.caizhitong.domain.vo.ItemVO;
import com.caizhitong.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class ViewQueryTest extends IntegrationTestBase {
    @Autowired
    ViewQueryService views;

    @Test
    void itemViewHasCategoryPathAndLowStock() {
        Long root = jdbc.queryForObject("INSERT INTO material_category(parent_id,name,level,path,safe_stock) VALUES (0,'VQ化学试剂',1,'/',10) RETURNING id", Long.class);
        jdbc.update("UPDATE material_category SET path = '/' || id || '/' WHERE id = ?", root);
        Long child = jdbc.queryForObject("INSERT INTO material_category(parent_id,name,level,path) VALUES (?,'VQ有机溶剂',2,'/') RETURNING id", Long.class, root);
        jdbc.update("UPDATE material_category SET path = ? WHERE id = ?", "/" + root + "/" + child + "/", child);
        // 子类目 safe_stock 为空, 材料也为空 -> 不继承到祖先(只继承直接类目)
        Long item = jdbc.queryForObject("INSERT INTO material_item(category_id,code,name,unit,unit_price,safe_stock,total_stock) VALUES (?,?,?,?,?,?,?) RETURNING id",
                Long.class, child, "MVQ0001", "无水乙醇", "瓶", new BigDecimal("12.50"), new BigDecimal("5"), new BigDecimal("3"));
        ItemVO vo = views.item(item);
        assertThat(vo.getCategoryPath()).isEqualTo("VQ化学试剂/VQ有机溶剂");
        assertThat(vo.getLowStock()).isTrue();
        assertThat(vo.getSafeStock()).isEqualByComparingTo("5");
    }
}
