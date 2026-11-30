package com.maragogi.maragobus.repository;

import com.maragogi.maragobus.entity.SolicitacaoCadastro;
import com.maragogi.maragobus.enums.StatusSolicitacaoCadastro;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface SolicitacaoCadastroRepository extends JpaRepository<SolicitacaoCadastro, UUID> {

    boolean existsByCpfAndStatusIn(String cpf, Collection<StatusSolicitacaoCadastro> statuses);

    boolean existsByEmailIgnoreCaseAndStatusIn(String email, Collection<StatusSolicitacaoCadastro> statuses);

    Optional<SolicitacaoCadastro> findByTokenVerificacaoHash(String tokenVerificacaoHash);
}