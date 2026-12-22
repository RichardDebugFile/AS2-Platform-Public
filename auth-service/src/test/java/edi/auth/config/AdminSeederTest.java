package edi.auth.config;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.Mockito.mock;

import edi.auth.repo.UserAccountRepository;
import edi.auth.svc.PasswordService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Con claves obligatorias (HU-23, AS2-163) el administrador inicial no usa la contrasena de ejemplo. */
class AdminSeederTest {

    private final UserAccountRepository users = mock(UserAccountRepository.class);
    private final PasswordService passwords = mock(PasswordService.class);

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {AdminSeeder.DEFAULT_PASSWORD, "  "})
    void conClavesObligatorias_rechazaLaContrasenaDeEjemploOVacia(String password) {
        assertThatThrownBy(() -> new AdminSeeder(users, passwords, "admin", password, "admin@example.com", true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ADMIN_PASSWORD");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void unaContrasenaPropia_seAcepta(boolean required) {
        String generated = "Clave-" + System.nanoTime();
        assertThatNoException().isThrownBy(
                () -> new AdminSeeder(users, passwords, "admin", generated, "admin@example.com", required));
    }

    @ParameterizedTest
    @ValueSource(strings = {AdminSeeder.DEFAULT_PASSWORD})
    void enDesarrollo_laDeEjemploSigueValiendo(String password) {
        assertThatNoException().isThrownBy(
                () -> new AdminSeeder(users, passwords, "admin", password, "admin@example.com", false));
    }
}
