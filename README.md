# Termo de Conferência (app Android)

Anexe os comprovantes e as fotos dos itens e gere o PDF executivo direto no celular, sem Termux.

- Lê o comprovante com OCR no próprio aparelho (ML Kit, funciona offline).
- Endireita e limpa a imagem do comprovante.
- Salva o PDF na pasta Download.

## Gerar o APK
O GitHub compila sozinho: a cada `git push` na branch `main`, o workflow `.github/workflows/apk.yml`
publica o arquivo `TermoConferencia.apk` em **Releases > APK mais recente**.

Instale o APK no celular (permita "instalar apps desconhecidos" para o navegador/gerenciador de arquivos).
