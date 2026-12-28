package com.omnibid.repository;

import com.omnibid.entity.UserOAuthAccount;
import com.omnibid.enums.OAuthProvider;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserOAuthAccountRepository extends JpaRepository<UserOAuthAccount, Long> {

    Optional<UserOAuthAccount> findByProviderAndProviderUserId(OAuthProvider provider, String providerUserId);

    Optional<UserOAuthAccount> findByUserIdAndProvider(Long userId, OAuthProvider provider);
}
