# Contributing

[Português](CONTRIBUTING.pt-BR.md)

- **Printer reports** help the most: which connection, paper and options worked or failed. Use the issue form.
- **Code** and comments are in English. Texts for users go in `values/strings.xml` and `values-pt-rBR/strings.xml`, always both.
- **Documentation** has an English and a Portuguese version. Change both.
- **Never use code from the Epson driver.** It is GPL and this project is MIT. Observe what the printer or the driver sends, and describe it in `docs/PROTOCOL.md`.
- Before opening a pull request, run `./gradlew :core:test :app:testDebugUnitTest :app:lintDebug`.

Start with [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).
