-- Baseline do schema inicial do MaragoBus (estado pré-V1_1).
-- Em bancos legados já existentes, o Flyway aplica baseline na versão 1.0 e executa a partir da V1_1.

CREATE TABLE IF NOT EXISTS usuarios (
                                        id UUID PRIMARY KEY,
                                        nome VARCHAR(120) NOT NULL,
    cpf VARCHAR(11) NOT NULL UNIQUE,
    telefone VARCHAR(11) NOT NULL,
    endereco VARCHAR(256) NOT NULL,
    foto VARCHAR(500),
    email VARCHAR(256) NOT NULL UNIQUE,
    senha VARCHAR(254) NOT NULL,
    ativo BOOLEAN NOT NULL DEFAULT TRUE,
    tipo_usuario VARCHAR(20) NOT NULL
    );

CREATE TABLE IF NOT EXISTS cursos (
                                      id UUID PRIMARY KEY,
                                      nome VARCHAR(150) NOT NULL UNIQUE,
    ativo BOOLEAN NOT NULL DEFAULT TRUE
    );

CREATE TABLE IF NOT EXISTS faculdades (
                                          id UUID PRIMARY KEY,
                                          nome VARCHAR(150) NOT NULL UNIQUE,
    ativo BOOLEAN NOT NULL DEFAULT TRUE
    );

CREATE TABLE IF NOT EXISTS cursos_ofertados (
                                                id UUID PRIMARY KEY,
                                                curso_id UUID NOT NULL REFERENCES cursos(id),
    faculdade_id UUID NOT NULL REFERENCES faculdades(id),
    modalidade_ensino VARCHAR(20) NOT NULL,
    ativo BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT uk_curso_faculdade_modalidade UNIQUE (curso_id, faculdade_id, modalidade_ensino)
    );

CREATE TABLE IF NOT EXISTS pontos_embarque (
                                               id UUID PRIMARY KEY,
                                               nome VARCHAR(150) NOT NULL UNIQUE,
    descricao VARCHAR(256),
    ativo BOOLEAN NOT NULL DEFAULT TRUE
    );

CREATE TABLE IF NOT EXISTS perfis_aluno (
                                            id UUID PRIMARY KEY,
                                            usuario_id UUID NOT NULL UNIQUE REFERENCES usuarios(id),
    curso_ofertado_id UUID NOT NULL REFERENCES cursos_ofertados(id),
    semestre_atual INTEGER NOT NULL,
    ponto_embarque_padrao_id UUID NOT NULL REFERENCES pontos_embarque(id)
    );

CREATE TABLE IF NOT EXISTS datas_sem_funcionamento (
                                                       id UUID PRIMARY KEY,
                                                       data DATE NOT NULL UNIQUE,
                                                       motivo VARCHAR(500) NOT NULL,
    administrador_responsavel_id UUID NOT NULL REFERENCES usuarios(id),
    data_hora_cadastro TIMESTAMP NOT NULL
    );

CREATE TABLE IF NOT EXISTS reservas (
                                        id UUID PRIMARY KEY,
                                        aluno_id UUID NOT NULL REFERENCES usuarios(id),
    ponto_embarque_id UUID NOT NULL REFERENCES pontos_embarque(id),
    data_utilizacao DATE NOT NULL,
    data_hora_reserva TIMESTAMP NOT NULL,
    status_reserva VARCHAR(30) NOT NULL,
    data_hora_cancelamento TIMESTAMP,
    ponto_embarque_nome_snapshot VARCHAR(150),
    faculdade_id_snapshot UUID,
    faculdade_nome_snapshot VARCHAR(150),
    curso_nome_snapshot VARCHAR(150),
    curso_id_snapshot UUID,
    curso_ofertado_id_snapshot UUID,
    modalidade_ensino_snapshot VARCHAR(20),
    semestre_snapshot INTEGER
    );

CREATE TABLE IF NOT EXISTS eventos_reserva (
                                               id UUID PRIMARY KEY,
                                               reserva_id UUID NOT NULL,
                                               aluno_id UUID NOT NULL,
                                               tipo_evento VARCHAR(40) NOT NULL,
    status_anterior VARCHAR(30),
    status_novo VARCHAR(30) NOT NULL,
    autor_id UUID,
    autor_nome_snapshot VARCHAR(150) NOT NULL,
    autor_tipo_snapshot VARCHAR(30),
    origem VARCHAR(10),
    motivo VARCHAR(500),
    data_hora_evento TIMESTAMP NOT NULL,
    data_utilizacao_snapshot DATE NOT NULL,
    ponto_embarque_id_snapshot UUID,
    ponto_embarque_nome_snapshot VARCHAR(150),
    faculdade_id_snapshot UUID,
    faculdade_nome_snapshot VARCHAR(150),
    curso_nome_snapshot VARCHAR(150)
    );

CREATE INDEX IF NOT EXISTS idx_eventos_reserva_reserva_data
    ON eventos_reserva (reserva_id, data_hora_evento);

CREATE INDEX IF NOT EXISTS idx_eventos_reserva_aluno_data
    ON eventos_reserva (aluno_id, data_hora_evento);

CREATE TABLE IF NOT EXISTS solicitacoes_advertencia (
                                                        id UUID PRIMARY KEY,
                                                        aluno_id UUID NOT NULL REFERENCES usuarios(id),
    motorista_solicitante_id UUID NOT NULL REFERENCES usuarios(id),
    descricao VARCHAR(1000) NOT NULL,
    data_hora_solicitacao TIMESTAMP NOT NULL,
    status VARCHAR(20) NOT NULL,
    administrador_responsavel_id UUID REFERENCES usuarios(id),
    data_hora_analise TIMESTAMP,
    observacao_analise VARCHAR(1000)
    );

CREATE TABLE IF NOT EXISTS advertencias (
                                            id UUID PRIMARY KEY,
                                            solicitacao_advertencia_id UUID NOT NULL UNIQUE REFERENCES solicitacoes_advertencia(id)
    );

CREATE TABLE IF NOT EXISTS suspensoes (
                                          id UUID PRIMARY KEY,
                                          advertencia_origem_id UUID NOT NULL UNIQUE REFERENCES advertencias(id),
    duracao VARCHAR(20) NOT NULL,
    data_inicio DATE NOT NULL,
    data_fim DATE NOT NULL,
    administrador_responsavel_id UUID NOT NULL REFERENCES usuarios(id),
    data_hora_aplicacao TIMESTAMP NOT NULL
    );

CREATE TABLE IF NOT EXISTS avisos_administrativos (
                                                      id UUID PRIMARY KEY,
                                                      titulo VARCHAR(150) NOT NULL,
    conteudo VARCHAR(2000) NOT NULL,
    escopo VARCHAR(20) NOT NULL,
    faculdade_destino_id UUID REFERENCES faculdades(id),
    administrador_responsavel_id UUID NOT NULL REFERENCES usuarios(id),
    data_hora_publicacao TIMESTAMP NOT NULL,
    data_hora_expiracao TIMESTAMP,
    arquivado BOOLEAN NOT NULL DEFAULT FALSE,
    data_hora_arquivamento TIMESTAMP,
    arquivado_por_id UUID REFERENCES usuarios(id)
    );

CREATE TABLE IF NOT EXISTS historico_versoes_avisos_administrativos (
                                                                        id UUID PRIMARY KEY,
                                                                        aviso_id UUID NOT NULL REFERENCES avisos_administrativos(id),
    numero_versao INTEGER NOT NULL,
    titulo VARCHAR(150) NOT NULL,
    conteudo VARCHAR(2000) NOT NULL,
    escopo VARCHAR(20) NOT NULL,
    faculdade_destino_id UUID REFERENCES faculdades(id),
    data_hora_expiracao TIMESTAMP,
    alterado_por_id UUID NOT NULL REFERENCES usuarios(id),
    data_hora_alteracao TIMESTAMP NOT NULL
    );

CREATE INDEX IF NOT EXISTS idx_hist_aviso_versao
    ON historico_versoes_avisos_administrativos (aviso_id, numero_versao);

CREATE TABLE IF NOT EXISTS leituras_avisos_alunos (
                                                      id UUID PRIMARY KEY,
                                                      aviso_id UUID NOT NULL REFERENCES avisos_administrativos(id),
    aluno_id UUID NOT NULL REFERENCES usuarios(id),
    data_hora_leitura TIMESTAMP NOT NULL,
    CONSTRAINT uk_leitura_aviso_aluno UNIQUE (aviso_id, aluno_id)
    );

CREATE TABLE IF NOT EXISTS distribuicoes_transporte (
                                                        id UUID PRIMARY KEY,
                                                        data_utilizacao DATE NOT NULL UNIQUE,
                                                        status VARCHAR(20) NOT NULL,
    versao BIGINT NOT NULL,
    numero_revisao INTEGER NOT NULL,
    ultimo_editor_id UUID NOT NULL REFERENCES usuarios(id),
    data_hora_ultima_edicao TIMESTAMP NOT NULL,
    publicado_por_id UUID REFERENCES usuarios(id),
    data_hora_publicacao TIMESTAMP
    );

CREATE TABLE IF NOT EXISTS itens_distribuicao_transporte (
                                                             id UUID PRIMARY KEY,
                                                             distribuicao_id UUID NOT NULL REFERENCES distribuicoes_transporte(id),
    faculdade_id UUID NOT NULL REFERENCES faculdades(id),
    motorista_id UUID NOT NULL REFERENCES usuarios(id),
    CONSTRAINT uk_item_distribuicao_faculdade UNIQUE (distribuicao_id, faculdade_id)
    );

CREATE TABLE IF NOT EXISTS historico_distribuicoes_transporte (
                                                                  id UUID PRIMARY KEY,
                                                                  distribuicao_id UUID NOT NULL REFERENCES distribuicoes_transporte(id),
    numero_revisao INTEGER NOT NULL,
    acao VARCHAR(20) NOT NULL,
    motorista_responsavel_id UUID NOT NULL REFERENCES usuarios(id),
    data_hora TIMESTAMP NOT NULL,
    resumo_alteracao VARCHAR(500) NOT NULL
    );