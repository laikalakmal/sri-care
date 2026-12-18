package lk.sricare;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

class ChatEndpointsTest {
    @Test
    void validatesMessageLengthAndTrimsWhitespace() {
        assertEquals("Hello support", ChatEndpoints.cleanBody("  Hello support  "));

        var blank = assertThrows(ResponseStatusException.class, () -> ChatEndpoints.cleanBody("   "));
        assertEquals(HttpStatus.BAD_REQUEST, blank.getStatusCode());

        var tooLong = assertThrows(ResponseStatusException.class, () -> ChatEndpoints.cleanBody("a".repeat(1001)));
        assertEquals(HttpStatus.BAD_REQUEST, tooLong.getStatusCode());
    }

    @Test
    void generatesTopicAwareDemoReplies() {
        assertTrue(ChatEndpoints.autoReply("CUST-001", "How do I pay my bill?").contains("Billing"));
        assertTrue(ChatEndpoints.autoReply("CUST-001", "Please help with roaming").contains("International roaming"));
        assertTrue(ChatEndpoints.autoReply("CUST-001", "Can I get a 1 GB data top-up?").contains("1 GB"));
        assertTrue(ChatEndpoints.autoReply("CUST-001", "Hello there").contains("CUST-001"));
    }

    @Test
    void rejectsUnauthorizedAgentReplies() {
        var endpoints = new ChatEndpoints(null, null, "test-secret", true);
        var error = assertThrows(ResponseStatusException.class, () -> endpoints.agentReply("wrong",
                new ChatEndpoints.AgentReplyRequest("CUST-001", "Hi")));
        assertEquals(HttpStatus.UNAUTHORIZED, error.getStatusCode());
    }
}
