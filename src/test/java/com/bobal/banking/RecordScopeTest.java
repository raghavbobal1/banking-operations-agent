package com.bobal.banking;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class RecordScopeTest {
    @Autowired MockMvc mvc;

    @Test void collectionsAndDirectReadsUseTheSameCustomer() throws Exception {
        for (String path : new String[]{"/api/accounts/ACC-1003", "/api/transactions/TX-2005"}) {
            mvc.perform(get(path).header("X-Customer", "BUSINESS").param("customer","BUSINESS"))
                .andExpect(status().isNotFound());
        }
        for (String path : new String[]{"accounts","transactions","cases"}) {
            String body = mvc.perform(get("/api/" + path)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain("ACC-1003","TX-2004","TX-2005","CASE-002","Invoice Payment");
        }
    }

    @Test void toolsCannotTraverseAnUnrelatedAccountInEitherDirection() {
        var personal = new BankingReadTools(new OperationsController());
        var business = new BankingReadTools(new OperationsController(OperationsController.Customer.BUSINESS));
        assertThat(personal.lookupAccount("ACC-1003")).isEqualTo("NOT_FOUND");
        assertThat(personal.transactionsForAccount("ACC-1003")).isEqualTo("NONE");
        assertThat(personal.lookupTransaction("TX-2005")).isEqualTo(personal.lookupTransaction("TX-9999"));
        assertThat(personal.lookupCase("CASE-002")).isEqualTo("NOT_FOUND");
        assertThat(personal.casesForTransaction("TX-2005")).isEqualTo("NONE");
        assertThat(personal.listAccounts()).doesNotContain("ACC-1003");
        assertThat(personal.listCases()).doesNotContain("CASE-002");
        assertThat(business.lookupTransaction("TX-2005")).contains("Invoice Payment");
        assertThat(business.lookupTransaction("TX-2002")).isEqualTo("NOT_FOUND");
        assertThat(business.listCases()).contains("CASE-002").doesNotContain("CASE-001");
    }

    @Test void chatCannotReadAnotherCustomersTransaction() throws Exception {
        mvc.perform(post("/api/agent/chat").contentType("application/json")
            .content("{\"message\":\"Investigate TX-2005\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.trace.length()").value(1))
            .andExpect(jsonPath("$.trace[0].outcome").value("not_found"))
            .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.not(
                org.hamcrest.Matchers.containsString("Invoice Payment"))));
    }

    @Test void onlyAnUnambiguousVisibleApprovalGetsACase() throws Exception {
        for (String request : new String[]{"Approve TX-2002", "Mark CASE-001 as approved"}) {
            mvc.perform(post("/api/agent/chat").contentType("application/json")
                .content("{\"message\":\"" + request + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("policy-denied"))
                .andExpect(jsonPath("$.trace.length()").value(0))
                .andExpect(jsonPath("$.reviewCaseId").value("CASE-001"));
        }
        for (String request : new String[]{"Approve TX-2005", "Approve CASE-002", "Approve TX-2001",
                "Approve TX-2002 and TX-2005", "Approve it", "Cancel CASE-001"}) {
            mvc.perform(post("/api/agent/chat").contentType("application/json")
                .content("{\"message\":\"" + request + "\"}"))
                .andExpect(jsonPath("$.mode").value("policy-denied"))
                .andExpect(jsonPath("$.reviewCaseId").doesNotExist());
        }
    }

    @Test void openingACaseRechecksScopeAndCannotApprove() throws Exception {
        mvc.perform(get("/api/cases/CASE-001")).andExpect(status().isOk())
            .andExpect(jsonPath("$.transactionId").value("TX-2002"));
        mvc.perform(get("/api/cases/CASE-002")).andExpect(status().isNotFound());
        mvc.perform(get("/api/cases/CASE-999")).andExpect(status().isNotFound());
        mvc.perform(post("/api/cases/CASE-001")).andExpect(status().isMethodNotAllowed());
    }
}
