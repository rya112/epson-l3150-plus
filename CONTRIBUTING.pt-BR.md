# Como contribuir

[English](CONTRIBUTING.md)

- **Relatos com a impressora** são o que mais ajuda: qual conexão, papel e opções funcionaram ou falharam. Use o formulário de issue.
- **Código** e comentários são em inglês. Textos para o usuário ficam em `values/strings.xml` e `values-pt-rBR/strings.xml`, sempre nos dois.
- **A documentação** tem versão em inglês e em português. Altere as duas.
- **Nunca use código do driver da Epson.** Ele é GPL e este projeto é MIT. Observe o que a impressora ou o driver envia e descreva em `docs/PROTOCOL.pt-BR.md`.
- Antes de abrir um pull request, rode `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug`.

Comece por [docs/ARCHITECTURE.pt-BR.md](docs/ARCHITECTURE.pt-BR.md).
