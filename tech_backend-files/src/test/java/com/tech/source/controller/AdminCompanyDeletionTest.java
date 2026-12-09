package com.tech.source.controller;

import com.tech.source.repository.BranchRepository;
import com.tech.source.repository.CompanyRepository;
import com.tech.source.repository.DeviceSessionRepository;
import com.tech.source.repository.MenuItemRepository;
import com.tech.source.repository.RolePrivilegeRepository;
import com.tech.source.repository.RoleRepository;
import com.tech.source.repository.UserRepository;
import com.tech.source.security.SecurityConfig;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import javax.crypto.SecretKey;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AdminCompanyDeletionTest {

    private static final Set<String> REMOVED_INVENTORY_TABLES = Set.of(
            "order_item_batch_allocations",
            "production_log_items",
            "waste_entries",
            "production_logs",
            "recipe_items",
            "storage_packet_activities",
            "storage_packets",
            "storage_stock",
            "stock_transfer_items",
            "stock_transfers",
            "stock_audit_items",
            "stock_audits",
            "storage_locations",
            "reconciliation_audits",
            "vendor_material_prices",
            "vendor_payments",
            "goods_receipt_items",
            "goods_receipts",
            "purchase_order_items",
            "purchase_orders",
            "stock_batches",
            "stock_movements",
            "ingredients",
            "ingredient_categories",
            "unit_conversions",
            "vendors"
    );

    @Mock private JdbcTemplate jdbcTemplate;
    @Mock private CompanyRepository companyRepository;
    @Mock private MenuItemRepository menuItemRepository;
    @Mock private RoleRepository roleRepository;
    @Mock private RolePrivilegeRepository rolePrivilegeRepository;
    @Mock private UserRepository userRepository;
    @Mock private BranchRepository branchRepository;
    @Mock private DeviceSessionRepository deviceSessionRepository;
    @Mock private PasswordEncoder passwordEncoder;

    @InjectMocks
    private AdminController adminController;

    @Test
    void deleteCompanyExecutesWithoutAnyObsoleteInventoryTables() {
        long targetCompanyId = 42L;

        ResponseEntity<?> response = adminController.deleteCompany(targetCompanyId);

        assertEquals(200, response.getStatusCode().value());

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, atLeastOnce()).update(sqlCaptor.capture(), eq(targetCompanyId));

        List<String> executedSql = sqlCaptor.getAllValues();
        for (String sql : executedSql) {
            String lower = sql.toLowerCase();
            for (String removedTable : REMOVED_INVENTORY_TABLES) {
                assertFalse(lower.matches(".*\\b" + removedTable + "\\b.*"),
                        "SQL must not reference removed inventory table '" + removedTable + "': " + sql);
            }
            assertTrue(lower.contains("where ") && lower.contains("= ?"),
                    "Every company cleanup DELETE must be scoped by company parameter: " + sql);
        }

        verify(companyRepository).deleteById(targetCompanyId);
        verifyNoMoreInteractions(companyRepository);
    }

    @Test
    void deleteCompanyDeletesActiveRecordsInForeignKeySafeOrderAndScopesToTargetCompany() {
        long targetCompanyId = 77L;

        ResponseEntity<?> response = adminController.deleteCompany(targetCompanyId);

        assertEquals(200, response.getStatusCode().value());

        InOrder inOrder = inOrder(jdbcTemplate, companyRepository);
        inOrder.verify(jdbcTemplate).update("DELETE FROM employee_shifts WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM employees WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_audit_logs WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_vendor_invoice_items WHERE vendor_invoice_id IN (SELECT id FROM inv_vendor_invoices WHERE company_id = ?)", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_vendor_invoices WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_whatsapp_logs WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_po_histories WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_production_variances WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_dish_stocks WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_recipe_versions WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_stock_movements WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_stock_audit_items WHERE audit_id IN (SELECT id FROM inv_stock_audits WHERE company_id = ?)", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_stock_audits WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_waste_entries WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_production_batch_items WHERE production_batch_id IN (SELECT id FROM inv_production_batches WHERE company_id = ?)", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_production_batches WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_vendor_payments WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_goods_receipt_items WHERE goods_receipt_id IN (SELECT id FROM inv_goods_receipts WHERE company_id = ?)", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_goods_receipts WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_purchase_order_items WHERE purchase_order_id IN (SELECT id FROM inv_purchase_orders WHERE company_id = ?)", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_purchase_orders WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_vendor_material_prices WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_recipe_items WHERE recipe_id IN (SELECT id FROM inv_recipes WHERE company_id = ?)", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_recipes WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_stock_transfer_items WHERE transfer_id IN (SELECT id FROM inv_stock_transfers WHERE company_id = ?)", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_stock_transfers WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_stock_batches WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_location_stocks WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_materials WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_vendors WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_storage_locations WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM inv_material_categories WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM payment_transactions WHERE order_id IN (SELECT id FROM customer_orders WHERE company_id = ?)", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM order_items WHERE order_id IN (SELECT id FROM customer_orders WHERE company_id = ?)", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM customer_orders WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM dishes WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM dish_categories WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM restaurant_tables WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM restaurant_settings WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM restaurant_printers WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM device_sessions WHERE email IN (SELECT email FROM users WHERE company_id = ?)", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM users WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM role_privileges WHERE role_id IN (SELECT id FROM roles WHERE company_id = ?)", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM roles WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM company_subscriptions WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM support_tickets WHERE company_id = ?", targetCompanyId);
        inOrder.verify(jdbcTemplate).update("DELETE FROM branches WHERE company_id = ?", targetCompanyId);
        inOrder.verify(companyRepository).deleteById(targetCompanyId);
    }

    @Test
    void deleteCompanyRollsBackTransactionOnDatabaseFailure() {
        long targetCompanyId = 99L;

        final boolean[] committed = {false};
        final boolean[] rolledBack = {false};
        final boolean[] rollbackOnlyAtRollback = {false};

        PlatformTransactionManager txManager = new AbstractPlatformTransactionManager() {
            @Override
            protected Object doGetTransaction() {
                return new Object();
            }

            @Override
            protected void doBegin(Object transaction, TransactionDefinition definition) {
            }

            @Override
            protected void doCommit(DefaultTransactionStatus status) {
                committed[0] = true;
            }

            @Override
            protected void doRollback(DefaultTransactionStatus status) {
                rolledBack[0] = true;
                rollbackOnlyAtRollback[0] = status.isRollbackOnly();
            }
        };

        TransactionInterceptor txInterceptor = new TransactionInterceptor(txManager, new AnnotationTransactionAttributeSource());
        ProxyFactory proxyFactory = new ProxyFactory(adminController);
        proxyFactory.addAdvice(txInterceptor);
        AdminController proxiedController = (AdminController) proxyFactory.getProxy();

        when(jdbcTemplate.update(eq("DELETE FROM customer_orders WHERE company_id = ?"), eq(targetCompanyId)))
                .thenThrow(new DataAccessResourceFailureException("Simulated DB failure"));

        ResponseEntity<?> response = proxiedController.deleteCompany(targetCompanyId);

        assertEquals(500, response.getStatusCode().value());
        assertTrue(rolledBack[0], "Transaction must be rolled back on failure");
        assertTrue(rollbackOnlyAtRollback[0], "Transaction must be marked rollback-only on failure");
        assertFalse(committed[0], "Transaction must not commit on failure");
        verify(companyRepository, never()).deleteById(any());
    }

    @Nested
    @SpringJUnitWebConfig(classes = SecurityTest.TestConfig.class)
    class SecurityTest {

        @Configuration
        @EnableWebMvc
        @Import({SecurityConfig.class, AdminController.class})
        static class TestConfig {
            @Bean SecretKey secretKey() { return Keys.secretKeyFor(SignatureAlgorithm.HS256); }
            @Bean JdbcTemplate jdbcTemplate() { return mock(JdbcTemplate.class); }
            @Bean CompanyRepository companyRepository() { return mock(CompanyRepository.class); }
            @Bean MenuItemRepository menuItemRepository() { return mock(MenuItemRepository.class); }
            @Bean RoleRepository roleRepository() { return mock(RoleRepository.class); }
            @Bean RolePrivilegeRepository rolePrivilegeRepository() { return mock(RolePrivilegeRepository.class); }
            @Bean UserRepository userRepository() { return mock(UserRepository.class); }
            @Bean BranchRepository branchRepository() { return mock(BranchRepository.class); }
            @Bean DeviceSessionRepository deviceSessionRepository() { return mock(DeviceSessionRepository.class); }
            @Bean PasswordEncoder passwordEncoder() { return mock(PasswordEncoder.class); }
        }

        @Autowired private WebApplicationContext wac;
        @Autowired private JdbcTemplate jdbcTemplate;
        @Autowired private CompanyRepository companyRepository;

        private MockMvc mockMvc() {
            return MockMvcBuilders.webAppContextSetup(wac)
                    .apply(SecurityMockMvcConfigurers.springSecurity())
                    .build();
        }

        @Test
        void unauthenticatedDeleteCompanyIsRejected() throws Exception {
            reset(jdbcTemplate, companyRepository);

            mockMvc().perform(delete("/api/admin/companies/42"))
                    .andExpect(status().isForbidden());

            verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));
            verify(companyRepository, never()).deleteById(any());
        }

        @Test
        @WithMockUser(username = "admin@billipop.com")
        void authenticatedDeleteCompanyIsAllowed() throws Exception {
            reset(jdbcTemplate, companyRepository);

            mockMvc().perform(delete("/api/admin/companies/42"))
                    .andExpect(status().isOk());

            verify(companyRepository).deleteById(42L);
        }
    }
}
