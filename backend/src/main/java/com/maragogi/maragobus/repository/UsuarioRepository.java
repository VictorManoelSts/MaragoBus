package com.maragogi.maragobus.repository;

import com.maragogi.maragobus.entity.Usuario;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import com.maragogi.maragobus.enums.TipoUsuario;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UsuarioRepository extends JpaRepository<Usuario, UUID> {

    // Serializa criação e cancelamento de reservas do mesmo aluno até o término da transação.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from Usuario u where u.id = :id")
    Optional<Usuario> findByIdParaCriarReserva(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from Usuario u where u.tipoUsuario = :tipo order by u.id")
    List<Usuario> bloquearPorTipoOrdenado(@Param("tipo") TipoUsuario tipo);

    Optional <Usuario> findByEmail(String email);

    Optional<Usuario> findByCpf(String cpf);

    @Query("select u.id from Usuario u where lower(trim(u.email)) = :email")
    Optional<UUID> buscarIdPorEmailNormalizado(@Param("email") String email);

    @Query("select u.senha from Usuario u where u.cpf = :cpf")
    Optional<String> buscarHashPorCpf(@Param("cpf") String cpf);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from Usuario u where u.cpf = :cpf")
    Optional<Usuario> bloquearPorCpf(@Param("cpf") String cpf);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from Usuario u where u.id = :id")
    Optional<Usuario> bloquearParaAutenticacao(@Param("id") UUID id);

    boolean existsByEmail(String email);

    boolean existsByCpf(String cpf);

    boolean existsByEmailIgnoreCase(String email);
    boolean existsByTipoUsuario(TipoUsuario tipoUsuario);
}
