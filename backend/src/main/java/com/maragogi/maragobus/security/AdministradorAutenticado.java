package com.maragogi.maragobus.security;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

public final class AdministradorAutenticado {

    private AdministradorAutenticado() {
    }

    public static UUID adminId(Authentication autenticacao) {
        if (autenticacao != null && autenticacao.isAuthenticated()
                && autenticacao.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()))) {
            Object principal = autenticacao.getPrincipal();
            if (principal instanceof UUID uuid) {
                return uuid;
            }
            if (principal instanceof String texto) {
                try {
                    return UUID.fromString(texto);
                } catch (IllegalArgumentException ignored) {
                    // Cai no 403 abaixo caso o principal não seja um UUID válido.
                }
            }
        }
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Identidade de administrador exigida.");
    }
}
