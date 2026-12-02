package com.maragogi.maragobus.repository;

import com.maragogi.maragobus.entity.CursoOfertado;
import com.maragogi.maragobus.enums.ModalidadeEnsino;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CursoOfertadoRepository extends JpaRepository<CursoOfertado, UUID> {
    @EntityGraph(attributePaths = {"curso", "faculdade"})
    @Query("""
            select oferta from CursoOfertado oferta
            where (:somenteAtivos = false or oferta.ativo = true)
              and oferta.faculdade.id = coalesce(:faculdadeId, oferta.faculdade.id)
            """)
    Page<CursoOfertado> listar(Pageable pagina, boolean somenteAtivos, UUID faculdadeId);

    @EntityGraph(attributePaths = {"curso", "faculdade"})
    @Query("""
            select oferta from CursoOfertado oferta
            where oferta.ativo = true and oferta.curso.ativo = true and oferta.faculdade.ativo = true
              and oferta.faculdade.id = coalesce(:faculdadeId, oferta.faculdade.id)
            """)
    Page<CursoOfertado> listarElegiveis(Pageable pagina, UUID faculdadeId);

    List<CursoOfertado> findAllByAtivoTrue();

    List<CursoOfertado> findByFaculdadeIdAndAtivoTrue(UUID faculdadeId);

    Optional<CursoOfertado>
    findByCursoIdAndFaculdadeIdAndModalidadeEnsino(
            UUID cursoId,
            UUID faculdadeId,
            ModalidadeEnsino modalidadeEnsino
    );
}
