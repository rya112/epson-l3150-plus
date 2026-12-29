# L3150 Plus

[English](README.md)

App Android que imprime PDFs e fotos na **Epson L3150**, com frente e verso guiado e livretos. Funciona na rede local ou por cabo USB, sem conta, anúncios ou nuvem.

> **Situação: versão inicial.** Frente e verso e impressão lenta foram confirmados em uma L3150 real por USB. Wi-Fi, livreto e papel fotográfico ainda precisam de relatos com impressoras reais.

Este é um projeto independente. Não é afiliado à Seiko Epson Corporation nem endossado por ela. Epson é marca de sua proprietária, citada apenas para indicar compatibilidade.

<p>
  <img src="docs/images/setup.png" width="200" alt="Preparação de uma impressão em frente e verso">
  <img src="docs/images/progress.png" width="200" alt="Mapa das folhas durante a impressão">
  <img src="docs/images/turn.png" width="200" alt="Como virar o maço">
  <img src="docs/images/help.png" width="200" alt="Guia para conectar a impressora">
</p>

## Download

Baixe o APK da [versão mais recente](https://github.com/rya112/epson-l3150-plus/releases/latest) e abra no celular. É preciso ter Android 9 ou superior, e o Android pede permissão para instalar apps de fora da loja. O `SHA256SUMS.txt` permite conferir o arquivo.

## Recursos

- Frente e verso em lotes, com instruções para virar o papel
- Livretos, em um caderno ou em vários
- 1, 2 ou 4 páginas por lado, intervalo de páginas, cópias e tons de cinza
- Orientação automática, retrato ou paisagem
- Fotos inteiras ou preenchendo a folha
- Impressão padrão, alta e lenta (em um só sentido), vários tipos e tamanhos de papel
- Brilho e contraste
- Prévia de cada lado antes de imprimir
- Avisa quando a impressora está sem papel e, por Wi-Fi, se ela está pronta e quando terminou
- Continua da folha certa depois de um atolamento, de uma queda de conexão ou de o Android fechar o app
- Seção de ajuda que verifica a conexão e guia a solução, inclusive quando a senha do Wi-Fi mudou, e também quando a impressão sai com falhas
- Digitaliza por Wi-Fi, em cores ou tons de cinza, e salva ou compartilha várias páginas em um único PDF, ou uma página em JPEG. As páginas podem ser giradas e recortadas
- Inicia o teste dos jatos e a limpeza da cabeça de impressão
- Modo desenvolvedor com log de impressão: toque 5 vezes na versão, na tela inicial
- Português do Brasil e inglês

A qualidade rascunho é uma opção **experimental**. Impressão sem bordas, digitalização por USB e nível de tinta não são suportados.

## Frente e verso

A L3150 não vira o papel sozinha. O app imprime as frentes de um lote, pede para você virar o maço e imprime os versos. A impressora recebe as páginas mais rápido do que imprime, então espere todas as folhas saírem antes de mexer no papel; o app pede essa confirmação. O lote padrão tem 20 folhas e o máximo é 30, o limite do manual da impressora. Se uma folha atolar, só aquele lote é afetado.

Antes do primeiro trabalho em frente e verso, abra **Impressora > Ajuste do frente e verso** e imprima o teste de 3 folhas. Duas chaves corrigem a ordem e a direção dos versos.

## Conexão

- **Wi-Fi:** a impressora é encontrada automaticamente, ou você digita o endereço IP. O app pede a rede Wi-Fi ao Android de forma explícita, para o tráfego não ir para os dados móveis. Ele tenta de novo enquanto a impressora acorda e refaz a busca se o endereço mudou. Reservar um IP para a impressora no roteador continua ajudando.
- **USB:** ligue o cabo da impressora ao celular com um adaptador OTG. Alguns celulares têm uma opção OTG nas configurações que precisa estar ativada. Se a impressora não aparecer, abra **Impressora > Mostrar detalhes do USB** e inclua esse texto em uma issue.

Um app não corrige sinal fraco. A L3150 só usa Wi-Fi de 2,4 GHz.

## Privacidade e segurança

- Só são aceitos endereços de rede privada. O Android exige a permissão `INTERNET` para abrir qualquer conexão de rede, inclusive local.
- Não há coleta de dados nem servidor.
- O log de impressão só existe no modo desenvolvedor e fica no celular. Ele nunca guarda o nome nem o conteúdo de um documento.
- Os documentos são copiados para o armazenamento privado e apagados ao fechar, ou na próxima abertura do app. A cópia de uma impressão interrompida é mantida para você poder continuar. Ela é apagada quando a impressão termina ou é descartada, ou na primeira abertura do app depois de 24 horas.
- As páginas digitalizadas ficam no armazenamento privado e são apagadas quando você sai da tela de digitalização. Se o app for fechado nessa tela, elas voltam por até 24 horas. O que você recorta fica fora do arquivo salvo ou compartilhado. Compartilhar cria uma cópia que só o app escolhido pode ler. Ela é apagada na próxima abertura do app.
- Os dados trafegam sem criptografia na rede local, na impressão e na digitalização. Evite redes não confiáveis.

## Compilação

É preciso ter JDK 17 e o SDK do Android (plataforma 37.2). No Windows, use `gradlew.bat`.

```sh
./gradlew :core:test :app:testDebugUnitTest   # testes
./gradlew :app:installDebug                    # compila e instala no celular conectado
```

Cada execução do CI também anexa um APK de depuração.

### Imprimir pelo computador

O mesmo motor tem uma versão de linha de comando, útil para testar a impressora sem o celular:

```sh
./gradlew :cli:installDist
cli/build/install/l3150plus/bin/l3150plus documento.pdf --preview saida --mode booklet
cli/build/install/l3150plus/bin/l3150plus documento.pdf --host 192.168.0.50 --mode duplex
cli/build/install/l3150plus/bin/l3150plus documento.pdf --usb /dev/usb/lp0 --quality high
```

### Organização do projeto

| Módulo | Conteúdo |
| --- | --- |
| `core` | Codificador do protocolo, planejamento das folhas, geometria e rede. Kotlin puro. |
| `cli` | Ferramenta de linha de comando |
| `app` | App Android |

Veja também a [arquitetura](docs/ARCHITECTURE.pt-BR.md), a [linguagem da impressora](docs/PROTOCOL.pt-BR.md), [como contribuir](CONTRIBUTING.pt-BR.md) e o [histórico de versões](CHANGELOG.pt-BR.md).

## Publicação

1. Crie uma chave de assinatura uma única vez e guarde um backup. Sem ela, os usuários não conseguem atualizar o app.
   ```sh
   keytool -genkeypair -keystore release.jks -alias l3150plus -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Em **Settings > Secrets and variables > Actions**, adicione `KEYSTORE_BASE64` (saída de `base64 -w0 release.jks`), `KEYSTORE_PASSWORD`, `KEY_ALIAS` e `KEY_PASSWORD`.
3. Aumente `versionCode` e `versionName` em `app/build.gradle.kts`, atualize os dois históricos e envie uma tag:
   ```sh
   git tag v1.0.0 && git push origin v1.0.0
   ```

## Licença

[MIT](LICENSE)
