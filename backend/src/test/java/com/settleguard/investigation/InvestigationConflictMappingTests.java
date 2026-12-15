package com.settleguard.investigation;

import com.settleguard.common.ApiProblems;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.RollbackException;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class InvestigationConflictMappingTests {
    @Test
    void nestedOptimisticConflictAtCommitReturnsSafeConflict() throws Exception {
        var response = MockMvcBuilders.standaloneSetup(new CommitFailureController())
                .setControllerAdvice(new ApiProblems()).build()
                .perform(get("/api/v1/investigations/00000000-0000-4000-8000-000000000001"))
                .andReturn().getResponse();
        assertEquals(409, response.getStatus());
        assertEquals("STALE_VERSION", new JsonMapper().readTree(response.getContentAsString()).path("code").asString());
        assertFalse(response.getContentAsString().contains("private database detail"));
    }

    @Test
    void unrelatedCommitFailureRemainsASanitizedServerError() throws Exception {
        var response = MockMvcBuilders.standaloneSetup(new CommitFailureController())
                .setControllerAdvice(new ApiProblems()).build()
                .perform(get("/api/v1/investigations/00000000-0000-4000-8000-000000000001/audit"))
                .andReturn().getResponse();
        assertEquals(500, response.getStatus());
        assertEquals("REQUEST_FAILED", new JsonMapper().readTree(response.getContentAsString()).path("code").asString());
        assertFalse(response.getContentAsString().contains("private database detail"));
    }

    @RestController
    static class CommitFailureController {
        @GetMapping("/api/v1/investigations/{id}")
        public void fail() {
            throw new TransactionSystemException("Commit failed",
                    new RollbackException("Transaction rolled back", new OptimisticLockException("private database detail")));
        }

        @GetMapping("/api/v1/investigations/{id}/audit")
        public void otherFailure() {
            throw new TransactionSystemException("Commit failed",
                    new RollbackException("Transaction rolled back", new IllegalStateException("private database detail")));
        }
    }
}
