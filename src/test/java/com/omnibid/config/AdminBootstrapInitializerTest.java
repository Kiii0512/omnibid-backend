package com.omnibid.config;

import com.omnibid.entity.User;
import com.omnibid.enums.UserRole;
import com.omnibid.enums.UserStatus;
import com.omnibid.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminBootstrapInitializerTest {

    @Mock
    private UserRepository userRepository;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Test
    @DisplayName("Tạo tài khoản ADMIN mới với mật khẩu BCrypt khi chưa tồn tại")
    void createsAdminWhenAbsentAndHashesPassword() {
        when(userRepository.existsByEmail("admin@omnibid.local")).thenReturn(false);

        AdminBootstrapInitializer initializer = new AdminBootstrapInitializer(userRepository, passwordEncoder);
        ReflectionTestUtils.setField(initializer, "initialAdminPassword", "StrongProdPass#99");

        initializer.run(null);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());

        User saved = captor.getValue();
        assertThat(saved.getEmail()).isEqualTo("admin@omnibid.local");
        assertThat(saved.getRole()).isEqualTo(UserRole.ADMIN);
        assertThat(saved.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(saved.getPasswordHash()).isNotEqualTo("StrongProdPass#99");
        assertThat(passwordEncoder.matches("StrongProdPass#99", saved.getPasswordHash())).isTrue();
    }

    @Test
    @DisplayName("Không ghi đè mật khẩu khi tài khoản ADMIN đã tồn tại (idempotent)")
    void doesNotOverwriteExistingAdmin() {
        when(userRepository.existsByEmail("admin@omnibid.local")).thenReturn(true);

        AdminBootstrapInitializer initializer = new AdminBootstrapInitializer(userRepository, passwordEncoder);
        ReflectionTestUtils.setField(initializer, "initialAdminPassword", "AnotherPass#456");

        initializer.run(null);

        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Fail-fast khi thiếu ADMIN_INITIAL_PASSWORD và ADMIN chưa tồn tại")
    void failsFastWhenInitialPasswordMissing() {
        when(userRepository.existsByEmail("admin@omnibid.local")).thenReturn(false);

        AdminBootstrapInitializer initializer = new AdminBootstrapInitializer(userRepository, passwordEncoder);
        ReflectionTestUtils.setField(initializer, "initialAdminPassword", "   ");

        assertThatThrownBy(() -> initializer.run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ADMIN_INITIAL_PASSWORD");
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Fail-fast khi ADMIN_INITIAL_PASSWORD vẫn giữ giá trị placeholder")
    void failsFastWhenInitialPasswordIsPlaceholder() {
        when(userRepository.existsByEmail("admin@omnibid.local")).thenReturn(false);

        AdminBootstrapInitializer initializer = new AdminBootstrapInitializer(userRepository, passwordEncoder);
        ReflectionTestUtils.setField(initializer, "initialAdminPassword", AdminBootstrapInitializer.PLACEHOLDER_PASSWORD);

        assertThatThrownBy(() -> initializer.run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ADMIN_INITIAL_PASSWORD");
        verify(userRepository, never()).save(any());
    }
}
