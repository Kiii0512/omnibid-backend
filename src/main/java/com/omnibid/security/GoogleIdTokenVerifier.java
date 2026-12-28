package com.omnibid.security;

public interface GoogleIdTokenVerifier {

    record VerifiedGoogleUser(
            String sub,
            String email,
            boolean emailVerified,
            String fullName,
            String pictureUrl
    ) {}

    VerifiedGoogleUser verify(String idToken);
}
