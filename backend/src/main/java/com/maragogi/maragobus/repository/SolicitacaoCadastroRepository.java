package com.maragogi.maragobus.repository;

import com.maragogi.maragobus.dto.cadastro.SolicitacaoCadastroAdminResponse;
import com.maragogi.maragobus.entity.SolicitacaoCadastro;
import com.maragogi.maragobus.enums.StatusSolicitacaoCadastro;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface SolicitacaoCadastroRepository extends JpaRepository<SolicitacaoCadastro, UUID> {

    Page<SolicitacaoCadastroAdminResponse> findByStatusOrderByCriadoEmAscIdAsc(
            StatusSolicitacaoCadastro status, Pageable pagina);

    boolean existsByCpfAndStatusIn(String cpf, Collection<StatusSolicitacaoCadastro> statuses);

    boolean existsByEmailIgnoreCaseAndStatusIn(String email, Collection<StatusSolicitacaoCadastro> statuses);

    boolean existsByCpfAndStatusInAndIdNot(String cpf, Collection<StatusSolicitacaoCadastro> statuses, UUID id);

    boolean existsByEmailIgnoreCaseAndStatusInAndIdNot(
            String email, Collection<StatusSolicitacaoCadastro> statuses, UUID id);

    Optional<SolicitacaoCadastro> findByTokenVerificacaoHash(String tokenVerificacaoHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SolicitacaoCadastro s where s.id = :id")
    Optional<SolicitacaoCadastro> bloquearPorId(@Param("id") UUID id);

    /**
     * Lock de linha (SELECT ... FOR UPDATE). Sob concorrência, a segunda transação reavalia o predicado após o
     * lock: se o hash já foi trocado (reemissão) ou anulado, a linha deixa de casar e o token é tratado como inválido.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SolicitacaoCadastro s where s.tokenVerificacaoHash = :hash")
    Optional<SolicitacaoCadastro> bloquearPorTokenHash(@Param("hash") String hash);

    /**
     * Libera CPF/e-mail das solicitações pendentes que atingiram o prazo definitivo.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update SolicitacaoCadastro s
               set s.status = :expirada,
                   s.tokenVerificacaoHash = null,
                   s.tokenExpiraEm = null,
                   s.versao = s.versao + 1
             where s.status = :pendente
               and s.expiraEm <= :agora
               and (s.cpf = :cpf or lower(s.email) = :email)
            """)
    int expirarPendentesDefinitivamenteVencidas(@Param("cpf") String cpf,
                                               @Param("email") String emailMinusculo,
                                               @Param("agora") Instant agora,
                                               @Param("pendente") StatusSolicitacaoCadastro pendente,
                                               @Param("expirada") StatusSolicitacaoCadastro expirada);
}
