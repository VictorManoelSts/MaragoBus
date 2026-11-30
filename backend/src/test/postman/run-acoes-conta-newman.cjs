const { execFileSync } = require('node:child_process');
const { createDecipheriv } = require('node:crypto');
const path = require('node:path');
const collection = require('./AcaoConta.postman_collection.json');

const [baseUrl, container] = process.argv.slice(2);
const templates = new Map([
    [1, 'VERIFICACAO_EMAIL'],
    [3, 'ALTERACAO_EMAIL'],
    [5, 'RECUPERACAO_SENHA'],
    [7, 'ATIVACAO_ADMINISTRATIVA']
]);

function carregarNewman() {
    const executavel = execFileSync('where.exe', ['newman.cmd'], { encoding: 'utf8' }).trim().split(/\r?\n/)[0];
    return require(path.resolve(path.dirname(executavel), '..', 'newman'));
}

function lerTokenFicticio(template) {
    const consulta = `select json_build_array(payload_seguro, destinatario, correlation_id)
        from email_outbox where tipo_template = '${template}' and status = 'PENDENTE'`;
    const resultado = execFileSync('docker', ['exec', container, 'psql', '-XAt', '-v', 'ON_ERROR_STOP=1',
        '-U', 'newman', '-d', 'maragobus_jwt_newman', '-c', consulta], { encoding: 'utf8' });
    const [envelope, destinatario, correlacao] = JSON.parse(resultado);
    if (!envelope.startsWith('v1.')) {
        throw new Error('Envelope inesperado');
    }
    const dados = Buffer.from(envelope.slice(3), 'base64url');
    const chave = Buffer.from(process.env.ACOES_CONTA_CHAVE_BASE64, 'base64');
    const cifra = createDecipheriv('aes-256-gcm', chave, dados.subarray(0, 12));
    cifra.setAAD(Buffer.from([template, destinatario, correlacao].join('\n'), 'utf8'));
    cifra.setAuthTag(dados.subarray(-16));
    return Buffer.concat([cifra.update(dados.subarray(12, -16)), cifra.final()]).toString('ascii');
}

async function executar() {
    if (!/^http:\/\/127\.0\.0\.1:\d+$/.test(baseUrl) || !/^maragobus-jwt-[a-f0-9]{32}$/.test(container)) {
        throw new Error('Banco descartável e API em loopback exigidos');
    }
    const newman = carregarNewman();
    let requisicoes = 0;
    let assercoes = 0;
    for (const [indice, pasta] of collection.item.entries()) {
        const variaveis = [{ key: 'baseUrl', value: baseUrl }];
        if (templates.has(indice)) {
            variaveis.push({ key: 'tokenAcao', value: lerTokenFicticio(templates.get(indice)) });
        }
        const resumo = await new Promise((resolve, reject) =>
            newman.run({ collection, folder: pasta.name, envVar: variaveis, reporters: [],
                silent: true, ignoreRedirects: true, timeoutRequest: 10000 }, (erro, resultado) =>
                erro ? reject(erro) : resolve(resultado)));
        if (resumo.run.failures.length > 0) {
            // Evita imprimir requisições, respostas e valores das variáveis.
            throw new Error('Pasta ' + (indice + 1));
        }
        requisicoes += resumo.run.stats.requests.total;
        assercoes += resumo.run.stats.assertions.total;
        process.stdout.write('Pasta ' + (indice + 1) + ' aprovada.\n');
    }
    process.stdout.write(`Newman: ${requisicoes} requisições, ${assercoes} asserções, 0 falhas.\n`);
}

executar().catch(erro => {
    const pasta = /^Pasta [1-8]$/.test(erro.message) ? ' em ' + erro.message : '';
    process.stderr.write('Falha no cenário Newman de ações de conta' + pasta + '.\n');
    process.exitCode = 1;
});
