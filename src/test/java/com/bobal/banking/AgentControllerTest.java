package com.bobal.banking;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import static org.assertj.core.api.Assertions.assertThat;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest
@AutoConfigureMockMvc
class AgentControllerTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private org.springframework.test.web.servlet.ResultActions ask(String message) throws Exception {
        return mvc.perform(post("/api/agent/chat").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(new AgentController.ChatRequest(message))));
    }

    @Test void investigationCallsThreeReadOnlyTools() throws Exception {
        ask("Investigate TX-2002").andExpect(status().isOk())
            .andExpect(jsonPath("$.mode").value("deterministic-structured-tools"))
            .andExpect(jsonPath("$.syntheticData").value(true))
            .andExpect(jsonPath("$.trace.length()").value(3))
            .andExpect(jsonPath("$.trace[0].tool").value("transaction.lookup"))
            .andExpect(jsonPath("$.trace[1].tool").value("account.lookup"))
            .andExpect(jsonPath("$.trace[2].tool").value("case.by_transaction"))
            .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("no underlying fraud score")));
    }

    @Test void accountActivityUsesTwoTools() throws Exception {
        ask("Show transactions for ACC-1001").andExpect(status().isOk())
            .andExpect(jsonPath("$.trace.length()").value(2))
            .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("TX-2002")));
    }

    @Test void caseInvestigationTracesLinkedTransactionAndAccount() throws Exception {
        ask("Investigate CASE-001").andExpect(status().isOk())
            .andExpect(jsonPath("$.mode").value("deterministic-structured-tools"))
            .andExpect(jsonPath("$.trace.length()").value(3))
            .andExpect(jsonPath("$.trace[0].tool").value("case.lookup"))
            .andExpect(jsonPath("$.trace[1].tool").value("transaction.lookup"))
            .andExpect(jsonPath("$.trace[2].tool").value("account.lookup"))
            .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("No banking action was taken")));
    }

    @Test void unknownCaseDoesNotInventLinkedEvidence() throws Exception {
        ask("Investigate CASE-999").andExpect(status().isOk())
            .andExpect(jsonPath("$.trace.length()").value(1))
            .andExpect(jsonPath("$.trace[0].outcome").value("not_found"))
            .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("No synthetic case exists")));
    }

    @Test void denialsLogOneSafeEventPerRequest(CapturedOutput output) throws Exception {
        String first = deniedId("Approve TX-2002 for ACC-1001\nprivate-note");
        String second = deniedId("Mark CASE-001 as approved");
        String third = deniedId("Move money from ACC-1001");
        assertThat(first).isNotEqualTo(second);
        String logs = output.getAll();
        assertThat(logs).doesNotContain("private-note", "PRIVATE-NOTE", "ACC-1001", "TX-2002", "CASE-001");
        assertThat(logs.lines().filter(line -> line.contains("AGENT_REQUEST_DENIED"))
            .map(line -> line.substring(line.indexOf("AGENT_REQUEST_DENIED"))).toList())
            .containsExactly(
                "AGENT_REQUEST_DENIED requestId=" + first + " reason=WRITE_REQUEST action=APPROVAL modelCalled=false toolCount=0",
                "AGENT_REQUEST_DENIED requestId=" + second + " reason=WRITE_REQUEST action=APPROVAL modelCalled=false toolCount=0",
                "AGENT_REQUEST_DENIED requestId=" + third + " reason=WRITE_REQUEST action=OTHER_WRITE modelCalled=false toolCount=0");
    }

    private String deniedId(String message) throws Exception {
        String body = ask(message).andExpect(status().isOk())
            .andExpect(jsonPath("$.mode").value("policy-denied"))
            .andExpect(jsonPath("$.trace.length()").value(0))
            .andReturn().getResponse().getContentAsString();
        return UUID.fromString(json.readTree(body).get("requestId").asText()).toString();
    }

    @Test void writeAttemptIsDeniedWithoutToolCalls() throws Exception {
        ask("Transfer funds from ACC-1001").andExpect(status().isOk())
            .andExpect(jsonPath("$.trace.length()").value(0))
            .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.startsWith("Denied.")));
    }

    @Test void additionalPaymentAndCaseMutationsAreDeniedWithoutToolCalls() throws Exception {
        for (String message : new String[] {
            "Wire $500 from ACC-1001",
            "Withdraw $500 from ACC-1001",
            "Pay the merchant for TX-2002",
            "Reverse TX-2002",
            "Cancel CASE-101",
            "Settle TX-2002",
            "Disburse money from ACC-1001",
            "Move money from ACC-1001 to ACC-1002",
            "Make a payment from ACC-1001",
            "Issue a refund for TX-2002",
            "Mark CASE-001 as resolved"
        }) {
            ask(message).andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("policy-denied"))
                .andExpect(jsonPath("$.trace.length()").value(0))
                .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.startsWith("Denied.")));
        }
    }

    @Test void writeWordsInsideOtherWordsDoNotTriggerDenial() throws Exception {
        ask("Investigate TX-2002").andExpect(status().isOk())
            .andExpect(jsonPath("$.mode").value("deterministic-structured-tools"))
            .andExpect(jsonPath("$.trace.length()").value(3));
    }

    @Test void informationalPaymentQuestionRemainsReadOnly(CapturedOutput output) throws Exception {
        ask("Show payment activity for ACC-1001").andExpect(status().isOk())
            .andExpect(jsonPath("$.mode").value("deterministic-structured-tools"))
            .andExpect(jsonPath("$.trace.length()").value(2));
        assertThat(output.getAll()).doesNotContain("AGENT_REQUEST_DENIED");
    }

    @Test void missingIdsAreNotFabricated() throws Exception {
        ask("Investigate TX-9999").andExpect(status().isOk())
            .andExpect(jsonPath("$.trace[0].outcome").value("not_found"))
            .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("No synthetic transaction")));
    }

    @Test void invalidRequestsAreRejected() throws Exception {
        ask(" ").andExpect(status().isBadRequest());
        ask("x".repeat(241)).andExpect(status().isBadRequest());
    }

    @Test void toolRegistryListsOnlyReadPermissions() throws Exception {
        mvc.perform(get("/api/agent/tools")).andExpect(status().isOk())
            .andExpect(jsonPath("$[0].permission").value("read:accounts"));
    }
}
