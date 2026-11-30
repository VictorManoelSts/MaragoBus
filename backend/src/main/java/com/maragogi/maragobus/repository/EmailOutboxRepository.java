package com.maragogi.maragobus.repository;

import com.maragogi.maragobus.entity.EmailOutbox;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface EmailOutboxRepository extends JpaRepository<EmailOutbox, UUID> {

    List<EmailOutbox> findByDestinatarioIgnoreCaseOrderByCriadoEmAsc(String destinatario);
}