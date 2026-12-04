package com.alumni.alumni_connect.controller;

import com.alumni.alumni_connect.dto.knowledge.KnowledgeReconciliationPage;
import com.alumni.alumni_connect.entity.User;
import com.alumni.alumni_connect.repository.UserRepository;
import com.alumni.alumni_connect.security.JwtUtil;
import com.alumni.alumni_connect.service.KnowledgeContributionService;
import com.alumni.alumni_connect.service.DatasetV2OwnerRegistry;
import com.alumni.alumni_connect.service.KnowledgeReconciliationRevisionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = true)
    @Import(KnowledgeReconciliationSecurityTest.TestControllerConfiguration.class)
class KnowledgeReconciliationSecurityTest {
    private static final String PATH = "/api/admin/knowledge/reconciliation";

    @TestConfiguration
    static class TestControllerConfiguration {
        @Bean
        KnowledgeReconciliationController reconciliationController(
                KnowledgeContributionService service, DatasetV2OwnerRegistry ownerRegistry) {
            // The production @Profile condition is asserted separately; this explicit bean
            // allows the normal SecurityFilterChain and method-security proxy to be tested.
            return new KnowledgeReconciliationController(service, ownerRegistry);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JwtUtil jwt;
    @MockBean KnowledgeContributionService service;
    @MockBean DatasetV2OwnerRegistry ownerRegistry;
    @MockBean KnowledgeReconciliationRevisionService reconciliationRevision;
    private User admin;
    private User student;
    private User alumni;

    @BeforeEach
    void users() {
        admin = user("ADMIN");
        student = user("STUDENT");
        alumni = user("ALUMNI");
        when(service.listForReconciliation(anyList(), anyInt(), nullable(String.class)))
                .thenReturn(new KnowledgeReconciliationPage(50, 0, null, false, 1, List.of()));
    }

    @Test
    void endpointRequiresAdminRoleAndDisablesCaching() throws Exception {
        mvc.perform(get(PATH).param("ownerIds", "1"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).param("ownerIds", "1")
                        .header("Authorization", bearer(student)))
                .andExpect(status().isForbidden());
        mvc.perform(get(PATH).param("ownerIds", "1")
                        .header("Authorization", bearer(alumni)))
                .andExpect(status().isForbidden());
        mvc.perform(get(PATH).param("ownerIds", "1")
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
        verify(ownerRegistry).requireExactRegisteredOwnerSet(List.of(1L));
        verify(service).listForReconciliation(List.of(1L), 50, null);
    }

    @Test
    void controllerDeclaresLocalTestOnlyProfileAndAdminMethodAuthority() throws Exception {
        Profile profile = KnowledgeReconciliationController.class.getAnnotation(Profile.class);
        assertEquals(List.of("local-test"), List.of(profile.value()));
        var method = KnowledgeReconciliationController.class.getMethod(
                "page", List.class, int.class, String.class);
        assertEquals("hasRole('ADMIN')",
                method.getAnnotation(org.springframework.security.access.prepost.PreAuthorize.class).value());
    }

    @Test
    void registeredOwnerSetMustPassBeforeAnyContributionRead() throws Exception {
        doThrow(new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.FORBIDDEN, "unregistered owner set"))
                .when(ownerRegistry).requireExactRegisteredOwnerSet(List.of(1L, 2L));

        mvc.perform(get(PATH).param("ownerIds", "1", "2")
                        .header("Authorization", bearer(admin)))
                .andExpect(status().isForbidden());

        verify(ownerRegistry).requireExactRegisteredOwnerSet(List.of(1L, 2L));
        verifyNoInteractions(service);
    }

    @Test
    void endpointBeanIsNotRegisteredOutsideLocalTestProfile() {
        try (var context = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("production");
            context.registerBean(KnowledgeContributionService.class, () -> mock(KnowledgeContributionService.class));
            context.registerBean(DatasetV2OwnerRegistry.class, () -> mock(DatasetV2OwnerRegistry.class));
            context.registerBean(KnowledgeReconciliationRevisionService.class,
                    () -> mock(KnowledgeReconciliationRevisionService.class));
            context.register(KnowledgeReconciliationController.class);
            context.refresh();
            assertEquals(0, context.getBeansOfType(KnowledgeReconciliationController.class).size());
        }
    }

    private User user(String role) {
        String email = role.toLowerCase() + "-reconciliation-" + UUID.randomUUID() + "@example.test";
        User user = new User("Synthetic Security Test", email, "not-used", role, "APPROVED");
        user.setEmailVerified(true);
        return users.save(user);
    }

    private String bearer(User user) {
        return "Bearer " + jwt.generateToken(user.getEmail(), user.getRole());
    }
}
