package com.maragogi.maragobus.exception;

public class CpfInvalidoException extends RegraNegocioException {
    public CpfInvalidoException() {
        super("O CPF informado é inválido.");
    }
}
