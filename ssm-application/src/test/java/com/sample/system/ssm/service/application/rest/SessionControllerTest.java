package com.sample.system.ssm.service.application.rest;

import com.sample.system.ssm.service.domain.handler.command.SessionCommandHandler;
import com.sample.system.ssm.service.domain.handler.query.SessionQueryHandler;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SessionControllerTest {
    private final SessionQueryHandler queries = mock(SessionQueryHandler.class);
    private final SessionCommandHandler commands = mock(SessionCommandHandler.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new SessionController(queries, commands)).build();

    @Test
    void invalidationReturnsNoContent() throws Exception {
        var id = UUID.randomUUID();
        mvc.perform(post("/api/v1/ssm/sessions/{id}/invalidate", id))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        verify(queries).invalidate(id);
    }

    @Test
    void malformedIdNeverReachesHandler() throws Exception {
        mvc.perform(post("/api/v1/ssm/sessions/bad-id/invalidate")).andExpect(status().isBadRequest());
        verifyNoInteractions(queries, commands);
    }

    @Test
    void missingBodyRejected() throws Exception {
        mvc.perform(post("/api/v1/ssm/sessions").contentType("application/json"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(commands, queries);
    }
}
