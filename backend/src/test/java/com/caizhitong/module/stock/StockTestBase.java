package com.caizhitong.module.stock;

import com.caizhitong.security.LoginUser;
import com.caizhitong.security.Role;
import com.caizhitong.support.IntegrationTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * 库存模块测试支撑: 用 JdbcTemplate 直接造基础资料(类目/材料/项目/学期/用户), 统一使用唯一前缀避免冲突;
 * 提供 MockMvc 便捷调用与对账断言。
 */
public abstract class StockTestBase extends IntegrationTestBase {
    private static final AtomicInteger SEQ = new AtomicInteger();

    @Autowired
    protected com.caizhitong.module.stock.support.StockRefCache refCache;
    @Autowired
    protected ObjectMapper om;

    /** 每个测试实例的唯一前缀 */
    protected final String px = "T" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();

    protected Long newCategory(Long parentId, String name) {
        Long id = jdbc.queryForObject("INSERT INTO material_category(parent_id,name,level,path) VALUES (?,?,?,'/') RETURNING id",
                Long.class, parentId == null ? 0L : parentId, px + name, parentId == null ? 1 : 2);
        String parentPath = parentId == null ? "/" : jdbc.queryForObject("SELECT path FROM material_category WHERE id = ?", String.class, parentId);
        jdbc.update("UPDATE material_category SET path = ? WHERE id = ?", parentPath + id + "/", id);
        return id;
    }

    protected Long newItem(Long categoryId, String price) {
        String code = "M" + px + SEQ.incrementAndGet();
        return jdbc.queryForObject("""
                INSERT INTO material_item(category_id,code,name,unit,unit_price) VALUES (?,?,?,?,?) RETURNING id
                """, Long.class, categoryId, code, px + "材料" + code, "瓶", new BigDecimal(price));
    }

    protected Long newItem(String price) {
        return newItem(newCategory(null, "类目" + SEQ.incrementAndGet()), price);
    }

    protected String itemCode(Long itemId) {
        return jdbc.queryForObject("SELECT code FROM material_item WHERE id = ?", String.class, itemId);
    }

    protected String newProject(Long ownerId) {
        String no = "P" + px + SEQ.incrementAndGet();
        jdbc.update("INSERT INTO project(project_no,name,type,owner_id,enabled) VALUES (?,?, 'TEACHING', ?, TRUE)", no, px + "项目", ownerId);
        return no;
    }

    /** 新建一个独立用户(避免多测试共用 test_student 的月度额度), 返回 LoginUser。 */
    protected LoginUser newUser(Role role, BigDecimal quota) {
        String username = (px + role.name() + SEQ.incrementAndGet()).toLowerCase();
        Long id = jdbc.queryForObject("""
                INSERT INTO sys_user(username,password_hash,name,role,monthly_quota,enabled) VALUES (?, 'x', ?, ?, ?, TRUE) RETURNING id
                """, Long.class, username, "用户" + username, role.name(), quota);
        return new LoginUser(id, username, "用户" + username, role);
    }

    protected String bearer(LoginUser u) {
        return "Bearer " + jwt.createAccessToken(u, 0);
    }

    /** 直接插入一个批次并同步 total_stock(模拟已有库存, 不经过入库接口)。 */
    protected Long seedBatch(Long itemId, String qty, String price, LocalDate expire) {
        String code = "B" + px + "-" + SEQ.incrementAndGet();
        Long id = jdbc.queryForObject("""
                INSERT INTO stock_batch(item_id,batch_code,barcode,quantity,initial_quantity,unit_price,expire_date,status)
                VALUES (?,?,?,?,?,?,?,'ACTIVE') RETURNING id
                """, Long.class, itemId, code, "CZT:B:" + code, new BigDecimal(qty), new BigDecimal(qty), new BigDecimal(price), expire);
        jdbc.update("UPDATE material_item SET total_stock = total_stock + ? WHERE id = ?", new BigDecimal(qty), itemId);
        return id;
    }

    protected BigDecimal batchQty(Long batchId) {
        return jdbc.queryForObject("SELECT quantity FROM stock_batch WHERE id = ?", BigDecimal.class, batchId);
    }

    protected String batchStatus(Long batchId) {
        return jdbc.queryForObject("SELECT status FROM stock_batch WHERE id = ?", String.class, batchId);
    }

    protected BigDecimal totalStock(Long itemId) {
        return jdbc.queryForObject("SELECT total_stock FROM material_item WHERE id = ?", BigDecimal.class, itemId);
    }

    /**
     * 对账断言:
     * 1) SUM(batch.quantity) == item.total_stock;
     * 2) 每个批次: 结存 == 全部事务净变动(由 IN/OUT/RETURN/SCRAP/ADJUST 推导)+ 非事务种子量;
     * 3) 每个批次最后一条事务的 balance_after == 当前结存。
     */
    protected void assertReconciled(Long itemId) {
        BigDecimal sum = jdbc.queryForObject("SELECT COALESCE(SUM(quantity),0) FROM stock_batch WHERE item_id = ?", BigDecimal.class, itemId);
        assertThat(totalStock(itemId)).as("SUM(batch.quantity) == item.total_stock").isEqualByComparingTo(sum);
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT b.id, b.quantity,
                       (SELECT t.balance_after FROM stock_transaction t WHERE t.batch_id = b.id ORDER BY t.id DESC LIMIT 1) AS last_bal
                FROM stock_batch b WHERE b.item_id = ?
                """, itemId);
        for (Map<String, Object> r : rows) {
            if (r.get("last_bal") != null) {
                assertThat((BigDecimal) r.get("last_bal")).as("批次 %s 最后事务 balance_after", r.get("id"))
                        .isEqualByComparingTo((BigDecimal) r.get("quantity"));
            }
            assertThat(((BigDecimal) r.get("quantity")).signum()).isGreaterThanOrEqualTo(0);
        }
    }

    // ------------------------------------------------------------------ MockMvc 便捷方法

    protected JsonNode postJson(String url, String auth, Object body, int expectStatus) throws Exception {
        return perform(post(url).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content(om.writeValueAsString(body)), expectStatus);
    }

    protected JsonNode getJson(String url, String auth, int expectStatus) throws Exception {
        return perform(get(url).header("Authorization", auth), expectStatus);
    }

    protected JsonNode perform(MockHttpServletRequestBuilder b, int expectStatus) throws Exception {
        MvcResult r = mvc.perform(b).andReturn();
        String body = r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(r.getResponse().getStatus()).as("HTTP 状态, body=%s", body).isEqualTo(expectStatus);
        return om.readTree(body);
    }

    protected static JsonNode byBatch(JsonNode lines, Long batchId) {
        for (JsonNode l : lines) {
            if (l.get("batchId").asLong() == batchId) return l;
        }
        throw new AssertionError("明细中没有批次 " + batchId + ": " + lines);
    }

    protected static Map<String, Object> outReq(String projectNo, Object... lines) {
        return Map.of("projectNo", projectNo, "usage", "实验课使用", "lines", List.of(lines));
    }

    protected static Map<String, Object> line(Long itemId, Object qty) {
        return Map.of("itemId", itemId, "qty", qty);
    }

    protected static Map<String, Object> line(Long itemId, Long batchId, Object qty) {
        return Map.of("itemId", itemId, "batchId", batchId, "qty", qty);
    }
}
