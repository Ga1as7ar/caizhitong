package com.caizhitong;

import com.caizhitong.security.Role;
import com.caizhitong.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApplicationSmokeTest extends IntegrationTestBase {

    @Test
    void contextLoadsAndHealthIsPublic() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void apiRequiresAuthentication() throws Exception {
        mvc.perform(get("/api/v1/not-exist"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(2001));
    }

    @Test
    void authenticatedUnknownApiReturns404() throws Exception {
        mvc.perform(get("/api/v1/not-exist").header("Authorization", tokenFor(Role.STUDENT)))
                .andExpect(status().isNotFound());
    }
}
