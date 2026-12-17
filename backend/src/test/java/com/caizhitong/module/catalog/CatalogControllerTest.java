package com.caizhitong.module.catalog;

import com.alibaba.excel.EasyExcel;
import com.caizhitong.module.ModuleTestSupport;
import com.caizhitong.security.Role;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CatalogControllerTest extends ModuleTestSupport {

    private long createCategory(String token, long parentId, String name, Object safeStock) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("parentId", parentId);
        body.put("name", name);
        if (safeStock != null) body.put("safeStock", safeStock);
        return data(postJson("/api/v1/categories", token, body).andExpect(status().isOk())).path("id").asLong();
    }

    private JsonNode createItem(String token, long categoryId, String name, Object safeStock) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("categoryId", categoryId);
        body.put("name", name);
        body.put("unit", "瓶");
        body.put("unitPrice", 12.5);
        body.put("brand", "国药");
        if (safeStock != null) body.put("safeStock", safeStock);
        return data(postJson("/api/v1/items", token, body).andExpect(status().isOk()));
    }

    private String pathOf(long id) {
        return jdbc.queryForObject("SELECT path FROM material_category WHERE id = ?", String.class, id);
    }

    private int levelOf(long id) {
        return jdbc.queryForObject("SELECT level FROM material_category WHERE id = ?", Integer.class, id);
    }

    private JsonNode findNode(JsonNode nodes, long id) {
        for (JsonNode n : nodes) {
            if (n.path("id").asLong() == id) return n;
            JsonNode c = findNode(n.path("children"), id);
            if (c != null) return c;
        }
        return null;
    }

    @Test
    void studentCannotCreateCategory() throws Exception {
        postJson("/api/v1/categories", tokenFor(Role.STUDENT), Map.of("parentId", 0, "name", uniq("s")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(2004));
        postJson("/api/v1/categories", null, Map.of("parentId", 0, "name", uniq("s")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void treeAssemblyPathsAndMoveSubtree() throws Exception {
        String lab = tokenFor(Role.LAB_ADMIN);
        String p = uniq("T");
        long a = createCategory(lab, 0, p + "A", null);
        long b = createCategory(lab, 0, p + "B", null);
        long a1 = createCategory(lab, a, p + "A1", null);
        long a11 = createCategory(lab, a1, p + "A11", null);
        assertThat(pathOf(a)).isEqualTo("/" + a + "/");
        assertThat(pathOf(a1)).isEqualTo("/" + a + "/" + a1 + "/");
        assertThat(pathOf(a11)).isEqualTo("/" + a + "/" + a1 + "/" + a11 + "/");
        assertThat(levelOf(a11)).isEqualTo(3);

        createItem(lab, a11, p + "物料1", null);
        createItem(lab, a1, p + "物料2", null);

        JsonNode tree = data(getJson("/api/v1/categories/tree", tokenFor(Role.GUEST)).andExpect(status().isOk()));
        JsonNode na = findNode(tree, a);
        assertThat(na).isNotNull();
        assertThat(na.path("itemCount").asLong()).isEqualTo(2);
        assertThat(na.path("children").get(0).path("id").asLong()).isEqualTo(a1);
        assertThat(na.path("children").get(0).path("children").get(0).path("itemCount").asLong()).isEqualTo(1);
        assertThat(na.has("path")).isFalse();

        // 禁止移动到自身子树 / 自身
        putJson("/api/v1/categories/" + a, lab, Map.of("parentId", a11, "name", p + "A"))
                .andExpect(status().isBadRequest());
        putJson("/api/v1/categories/" + a, lab, Map.of("parentId", a, "name", p + "A"))
                .andExpect(status().isBadRequest());

        // 将 A1 子树移到 B 下: 子树 path/level 一次性更新
        putJson("/api/v1/categories/" + a1, lab, Map.of("parentId", b, "name", p + "A1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.parentId").value(b))
                .andExpect(jsonPath("$.data.level").value(2));
        assertThat(pathOf(a1)).isEqualTo("/" + b + "/" + a1 + "/");
        assertThat(pathOf(a11)).isEqualTo("/" + b + "/" + a1 + "/" + a11 + "/");
        assertThat(levelOf(a11)).isEqualTo(3);
        assertThat(pathOf(a)).isEqualTo("/" + a + "/");

        // 缓存已失效: 树反映移动结果
        tree = data(getJson("/api/v1/categories/tree", lab));
        assertThat(findNode(tree, a).path("itemCount").asLong()).isZero();
        assertThat(findNode(tree, b).path("itemCount").asLong()).isEqualTo(2);

        // 移动为根: level 全部减 1
        putJson("/api/v1/categories/" + a1, lab, Map.of("parentId", 0, "name", p + "A1")).andExpect(status().isOk());
        assertThat(pathOf(a11)).isEqualTo("/" + a1 + "/" + a11 + "/");
        assertThat(levelOf(a1)).isEqualTo(1);
        assertThat(levelOf(a11)).isEqualTo(2);

        // 材料分类路径名称随之更新
        getJson("/api/v1/items?keyword=" + p + "物料1", lab)
                .andExpect(jsonPath("$.data.records[0].categoryPath").value(p + "A1/" + p + "A11"));

        // 删除: 有子类目/材料 -> 3001
        deleteReq("/api/v1/categories/" + a1, lab).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(3001));
        deleteReq("/api/v1/categories/" + a11, lab).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(3001));
        deleteReq("/api/v1/categories/" + b, lab).andExpect(status().isOk());
        getJson("/api/v1/categories/" + b, lab).andExpect(status().isNotFound());
        getJson("/api/v1/categories/" + a11, lab)
                .andExpect(jsonPath("$.data.fullName").value(p + "A1/" + p + "A11"));
    }

    @Test
    void itemPagingSubtreeFilterAndLowStock() throws Exception {
        String lab = tokenFor(Role.LAB_ADMIN);
        String p = uniq("P");
        long root = createCategory(lab, 0, p + "根", new BigDecimal("10"));
        long child = createCategory(lab, root, p + "子", null);
        long other = createCategory(lab, 0, p + "其它", null);
        JsonNode i1 = createItem(lab, root, p + "乙醇", null);          // 继承类目安全库存 10, 库存 0 -> low
        JsonNode i2 = createItem(lab, child, p + "丙酮", 5);            // 安全库存 5
        createItem(lab, other, p + "烧杯", null);                       // 无安全库存
        assertThat(i1.path("code").asText()).matches("M\\d{6}");
        assertThat(i1.path("lowStock").asBoolean()).isTrue();
        assertThat(i1.path("safeStock").decimalValue()).isEqualByComparingTo("10");
        // 丙酮库存补到 8 (>5) -> 非低库存
        jdbc.update("UPDATE material_item SET total_stock = 8 WHERE id = ?", i2.path("id").asLong());

        String guest = tokenFor(Role.GUEST);
        getJson("/api/v1/items?categoryId=" + root + "&size=50", guest)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2));
        getJson("/api/v1/items?categoryId=" + child, guest)
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].name").value(p + "丙酮"))
                .andExpect(jsonPath("$.data.records[0].categoryPath").value(p + "根/" + p + "子"));
        getJson("/api/v1/items?categoryId=" + root + "&lowStock=true", guest)
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].id").value(i1.path("id").asLong()));
        // keyword: 匹配名称/编码/品牌(不区分大小写)
        getJson("/api/v1/items?keyword=" + p, guest).andExpect(jsonPath("$.data.total").value(3));
        getJson("/api/v1/items?keyword=" + i2.path("code").asText().toLowerCase(), guest)
                .andExpect(jsonPath("$.data.total").value(1));
        // 通配符被转义, 不会匹配全部
        getJson("/api/v1/items?keyword=%25%25" + p, guest).andExpect(jsonPath("$.data.total").value(0));
        // 分页
        getJson("/api/v1/items?keyword=" + p + "&page=2&size=2", guest)
                .andExpect(jsonPath("$.data.records.length()").value(1))
                .andExpect(jsonPath("$.data.page").value(2))
                .andExpect(jsonPath("$.data.size").value(2));

        // 详情含批次
        long itemId = i2.path("id").asLong();
        jdbc.update("INSERT INTO stock_batch (item_id, batch_code, barcode, quantity, initial_quantity, unit_price) "
                + "VALUES (?, ?, ?, 8, 8, 12.5)", itemId, uniq("B"), "CZT:B:x");
        getJson("/api/v1/items/" + itemId, guest)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.batches.length()").value(1))
                .andExpect(jsonPath("$.data.totalStock").value(8));
        // 有库存不能删除
        deleteReq("/api/v1/items/" + itemId, lab).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(3002));
        deleteReq("/api/v1/items/" + i1.path("id").asLong(), lab).andExpect(status().isOk());
        getJson("/api/v1/items/" + i1.path("id").asLong(), guest).andExpect(status().isNotFound());
    }

    @Test
    void updateItemKeepsTotalStockAndRejectsDuplicateCode() throws Exception {
        String lab = tokenFor(Role.LAB_ADMIN);
        long cat = createCategory(lab, 0, uniq("U"), null);
        JsonNode item = createItem(lab, cat, uniq("物料"), null);
        long id = item.path("id").asLong();
        jdbc.update("UPDATE material_item SET total_stock = 7 WHERE id = ?", id);
        Map<String, Object> body = new HashMap<>();
        body.put("categoryId", cat);
        body.put("name", "改名");
        body.put("unit", "盒");
        body.put("unitPrice", 3);
        body.put("totalStock", 999);   // 应被忽略
        putJson("/api/v1/items/" + id, lab, body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("改名"))
                .andExpect(jsonPath("$.data.totalStock").value(7))
                .andExpect(jsonPath("$.data.code").value(item.path("code").asText()));
        JsonNode other = createItem(lab, cat, uniq("物料"), null);
        body.put("code", other.path("code").asText());
        putJson("/api/v1/items/" + id, lab, body).andExpect(status().isConflict());
    }

    @Test
    void itemQrcodePng() throws Exception {
        String lab = tokenFor(Role.LAB_ADMIN);
        long cat = createCategory(lab, 0, uniq("Q"), null);
        long id = createItem(lab, cat, uniq("物料"), null).path("id").asLong();
        byte[] png = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/v1/items/" + id + "/qrcode?size=200").header("Authorization", tokenFor(Role.GUEST)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=86400")))
                .andReturn().getResponse().getContentAsByteArray();
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
        assertThat(img).isNotNull();
        assertThat(img.getWidth()).isEqualTo(200);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/v1/items/999999999/qrcode").header("Authorization", lab))
                .andExpect(status().isNotFound());
    }

    @Test
    void importItemsAndTemplate() throws Exception {
        String lab = tokenFor(Role.LAB_ADMIN);
        String p = uniq("I");
        long root = createCategory(lab, 0, p + "化学试剂", null);
        String code = uniq("C").toUpperCase();
        long child = data(postJson("/api/v1/categories", lab,
                Map.of("parentId", root, "name", p + "有机溶剂", "code", code, "unit", "瓶"))).path("id").asLong();

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/v1/items/import-template").header("Authorization", lab))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")));

        List<List<String>> head = List.of(List.of("类目编码或类目名称路径"), List.of("名称"), List.of("品牌"), List.of("型号"),
                List.of("规格"), List.of("单位"), List.of("单价"), List.of("安全库存"), List.of("货位"));
        List<List<Object>> rows = List.of(
                List.of(code, p + "乙醇", "国药", "AR", "500ml", "", "25.5", "10", "A-01"),      // 编码定位, 单位继承类目
                List.of(p + "化学试剂/" + p + "有机溶剂", p + "丙酮", "", "", "", "瓶", "18", "", ""), // 名称路径定位
                List.of("不存在的类目", p + "甲醇", "", "", "", "瓶", "1", "", ""),
                List.of(code, "", "", "", "", "瓶", "-1", "abc", ""));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        EasyExcel.write(out).head(head).sheet("材料").doWrite(rows);
        MockMultipartFile file = new MockMultipartFile("file", "items.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", out.toByteArray());
        JsonNode r = data(mvc.perform(multipart("/api/v1/items/import").file(file).header("Authorization", lab))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(2))
                .andExpect(jsonPath("$.data.failed").value(2)));
        assertThat(r.path("errors").get(0).path("row").asInt()).isEqualTo(4);
        assertThat(r.path("errors").get(1).path("message").asText()).contains("名称不能为空", "单价不能为负", "安全库存不是有效数字");

        JsonNode page = data(getJson("/api/v1/items?categoryId=" + child + "&size=10", lab));
        assertThat(page.path("total").asInt()).isEqualTo(2);
        for (JsonNode it : page.path("records")) {
            assertThat(it.path("code").asText()).matches("M\\d{6}");
            assertThat(it.path("unit").asText()).isEqualTo("瓶");
        }
        // 类目树 itemCount 随导入更新(缓存失效)
        JsonNode tree = data(getJson("/api/v1/categories/tree", lab));
        JsonNode node = null;
        for (JsonNode n : tree) if (n.path("id").asLong() == root) node = n;
        assertThat(node).isNotNull();
        assertThat(node.path("itemCount").asInt()).isEqualTo(2);
    }

    @Test
    void supplierCrud() throws Exception {
        String purchaser = tokenFor(Role.PURCHASER);
        String name = uniq("供应商");
        postJson("/api/v1/suppliers", tokenFor(Role.STUDENT), Map.of("name", name)).andExpect(status().isForbidden());
        long id = data(postJson("/api/v1/suppliers", purchaser, Map.of("name", name, "contact", "王经理"))
                .andExpect(status().isOk())).path("id").asLong();
        postJson("/api/v1/suppliers", purchaser, Map.of("name", name)).andExpect(status().isConflict());
        getJson("/api/v1/suppliers?keyword=" + name, tokenFor(Role.STUDENT))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].contact").value("王经理"));
        getJson("/api/v1/suppliers/options", tokenFor(Role.STUDENT)).andExpect(status().isOk());
        putJson("/api/v1/suppliers/" + id, purchaser, Map.of("name", name, "phone", "123"))
                .andExpect(jsonPath("$.data.phone").value("123"));
        deleteReq("/api/v1/suppliers/" + id, purchaser).andExpect(status().isOk());
        getJson("/api/v1/suppliers?keyword=" + name, purchaser).andExpect(jsonPath("$.data.total").value(0));
    }
}
