CREATE EXTENSION IF NOT EXISTS pgcrypto;

INSERT INTO usuarios (id, nome, cpf, telefone, endereco, email, senha, tipo_usuario)
SELECT id::uuid, nome, cpf, '82911111111', 'Centro', email,
       crypt('SenhaFicticia89!', gen_salt('bf', 10)), tipo
FROM (VALUES
    ('10000000-0000-4000-8000-000000000001', 'Aluno ficticio', '52998224725', 'aluno@example.test', 'ALUNO'),
    ('10000000-0000-4000-8000-000000000002', 'Motorista ficticio', '12345678909', 'motorista@example.test', 'MOTORISTA'),
    ('10000000-0000-4000-8000-000000000003', 'Admin ficticio', '39053344705', 'admin@example.test', 'ADMIN')
) AS contas(id, nome, cpf, email, tipo);
