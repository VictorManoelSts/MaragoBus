package com.maragogi.maragobus.entity;

import java.time.Instant;

public record RefreshToken(SessaoAutenticada sessao, Instant consumidoEm) {}
