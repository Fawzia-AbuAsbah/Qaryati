package com.qaryati.integration.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.qaryati.security.entity.Role;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class SyntheticDemoFixturesTest {

    @Test
    void createsOnlyClearlySyntheticRoleSeparatedAccounts() {
        List<SyntheticDemoFixtures.Account> accounts = SyntheticDemoFixtures.accounts("run20261130");
        assertEquals(List.of("ADMIN", "EDITOR", "VIEWER"), accounts.stream().map(
                SyntheticDemoFixtures.Account::roleCode).toList());
        assertTrue(accounts.stream().allMatch(account -> account.username().startsWith("demo-")
                && account.email().endsWith("@example.invalid")));
    }

    @Test
    void passwordIsSuppliedByCallerAndOnlyItsHashIsStored() {
        SyntheticDemoFixtures.Account account = SyntheticDemoFixtures.accounts("run20261130").getFirst();
        Role role = new Role("ADMIN", "Synthetic test role");
        PasswordEncoder encoder = encoder();

        var user = SyntheticDemoFixtures.enabledUser(account, role, "provided-at-runtime", encoder);

        assertEquals("encoded:provided-at-runtime", user.getPasswordHash());
        assertEquals(1, user.getRoles().size());
        assertTrue(user.isEnabled());
    }

    @Test
    void rejectsUnsafeRunIdsAndMismatchedRoles() {
        assertThrows(IllegalArgumentException.class, () -> SyntheticDemoFixtures.accounts("outside scope"));
        SyntheticDemoFixtures.Account account = SyntheticDemoFixtures.accounts("run20261130").get(1);
        assertThrows(IllegalArgumentException.class, () -> SyntheticDemoFixtures.enabledUser(account,
                new Role("VIEWER", "Wrong role"), "provided-at-runtime", encoder()));
    }

    private static PasswordEncoder encoder() {
        return new PasswordEncoder() {
            @Override public String encode(CharSequence value) { return "encoded:" + value; }
            @Override public boolean matches(CharSequence raw, String encoded) {
                return encoded.equals("encoded:" + raw);
            }
        };
    }
}
