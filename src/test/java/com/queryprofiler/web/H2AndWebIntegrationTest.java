package com.queryprofiler.web;

import com.queryprofiler.core.model.DatabaseEngine;
import com.queryprofiler.core.model.ParameterizedQuery;
import com.queryprofiler.core.QueryProfilerService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class H2AndWebIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private QueryProfilerService profilerService;

    @Test
    void parameterizedQueryExecutesCleanlyAgainstH2InReadOnlyMode() throws Exception {
        String jdbcUrl = "jdbc:h2:mem:profiler_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        try (Connection conn = DriverManager.getConnection(jdbcUrl, "sa", "")) {
            try (Statement st = conn.createStatement()) {
                st.execute("CREATE TABLE IF NOT EXISTS orders (id INT PRIMARY KEY, customer_id INT, status VARCHAR(20), total_amount DECIMAL(10,2))");
                st.execute("DELETE FROM orders");
                for (int i = 1; i <= 500; i++) {
                    st.execute("INSERT INTO orders VALUES (" + i + ", " + (i % 10) + ", '" + (i % 2 == 0 ? "PAID" : "OPEN") + "', " + (i * 1.5) + ")");
                }
            }

            String adHocSql = "SELECT id, total_amount FROM orders WHERE customer_id = 2 AND status = 'PAID' AND total_amount > 100";
            ParameterizedQuery pq = profilerService.parameterize(DatabaseEngine.POSTGRES, adHocSql);

            conn.setReadOnly(true);
            try (PreparedStatement ps = conn.prepareStatement(pq.positionalTemplate())) {
                ps.setInt(1, Integer.parseInt(pq.bindings().get(0).originalValue()));
                ps.setString(2, pq.bindings().get(1).originalValue());
                ps.setDouble(3, Double.parseDouble(pq.bindings().get(2).originalValue()));
                try (ResultSet rs = ps.executeQuery()) {
                    int count = 0;
                    while (rs.next()) {
                        count++;
                    }
                    assertTrue(count > 0);
                }
            }
        }
    }

    @Test
    void webApiHealthSamplesAndAnalyzeEndpointsWork() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/api/samples"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("pg-seq-scan"));

        String body = """
                {
                  "engine": "POSTGRES",
                  "query": "SELECT id FROM orders WHERE customer_id = 42 AND status = 'PAID'"
                }
                """;
        mockMvc.perform(post("/api/parameterize")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.templateHash").isNotEmpty())
                .andExpect(jsonPath("$.bindings.length()").value(2));
    }
}
