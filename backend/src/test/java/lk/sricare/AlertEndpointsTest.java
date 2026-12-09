package lk.sricare;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AlertEndpointsTest {
    @Test
    void readsAlertsForTheTokenSubjectAndPreventsCaching() {
        var db = mock(JdbcClient.class);
        var query = mock(JdbcClient.StatementSpec.class);
        @SuppressWarnings("unchecked")
        JdbcClient.MappedQuerySpec<AlertEndpoints.Alert> results = mock(JdbcClient.MappedQuerySpec.class);
        var alert = new AlertEndpoints.Alert(UUID.randomUUID(), "SMS", "SENT", "Your bill is due",
                OffsetDateTime.parse("2026-12-09T10:00:00Z"));
        when(db.sql(contains("where customer_id = ?"))).thenReturn(query);
        when(query.param("CUST-002")).thenReturn(query);
        when(query.query(ArgumentMatchers.<RowMapper<AlertEndpoints.Alert>>any())).thenReturn(results);
        when(results.list()).thenReturn(List.of(alert));

        var customer = Jwt.withTokenValue("test-token").header("alg", "RS256").subject("CUST-002").build();
        var response = new AlertEndpoints(db).alerts(customer);

        verify(query).param("CUST-002");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getBody()).containsExactly(alert);
    }
}
