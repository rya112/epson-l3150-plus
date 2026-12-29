# Arquitetura

[English](ARCHITECTURE.md)

O `core` não conhece o Android. `app` e `cli` dependem dele, nunca o contrário.

## Do arquivo ao papel

1. `DocumentLoader` copia o arquivo compartilhado para o armazenamento privado e o abre como `DocumentSource`.
2. `SheetPlanner.sheets` distribui as páginas nas folhas (só frente, frente e verso, livreto).
3. `SheetPlanner.passes` divide as folhas em passadas: tudo que é impresso sem mexer no papel.
4. `PrintEngine` executa uma passada por vez e publica um `PrintState`.
5. `PrintJob` pede faixas de 1024 linhas a um `SideRenderer`, e `EscprWriter` as codifica.
6. Uma `PrinterSession` (Wi-Fi ou USB) transporta os bytes.

## Do vidro ao arquivo

1. `ScanTask` encontra a impressora no Wi-Fi e espera o scanner ficar livre.
2. `WsScanner` inicia a digitalização e recebe um JPEG.
3. `ScanStore` guarda cada página em um arquivo privado, para sobreviverem ao fim do processo.
4. `ScanFiles` salva ou compartilha as páginas, e `ImagePdf` coloca os mesmos JPEGs em um PDF. Uma página girada só é comprimida de novo quando é guardada em JPEG, e uma recortada sempre, para nada fora do recorte ficar no arquivo.

## Decisões

- **O motor vive mais que as telas.** Ele pertence ao `PlusApp`, e o `PrintService` mantém o processo vivo durante um trabalho.
- **Os dados nunca são reenviados automaticamente.** A impressora guarda páginas na memória, então o app não sabe o que saiu. Depois de uma falha, o usuário informa quantas folhas estão boas.
- **O usuário confirma que o papel saiu.** O fim dos dados não é o fim da impressão. Por Wi-Fi, o motor também lê o estado da impressora, mas só para informar: uma resposta que falta não muda nada.
- **Um trabalho aberto é salvo antes de cada etapa**, pelo `JobFile`, para sobreviver ao fim do processo. A posição é gravada antes de os dados saírem, e removida se não puder ser gravada: uma posição antiga faria imprimir folhas duas vezes. Quando o app abre de novo, o usuário escolhe continuar ou descartar, e o motor volta a esperar uma resposta.
- **As páginas são pintadas em faixas**, para nunca manter uma página inteira (cerca de 48 MB) na memória.
- **O `PrintEngine` recebe a conexão, o renderizador e os serviços do sistema**, o que permite testar sem celular nem impressora.
- **Uma digitalização nunca é iniciada duas vezes automaticamente.** Só a conexão e a leitura do estado são repetidas.
- **A tela inicial só lê o estado por Wi-Fi**, e só enquanto está visível. Por USB, isso abriria uma conexão que uma impressão pode precisar.
- **O Wi-Fi é pedido de forma explícita**, porque o Android pode preferir os dados móveis quando o Wi-Fi está sem internet.

## Limites conhecidos

- O `MainViewModel` guarda o estado de todas as telas de preparação. O scanner tem o seu próprio, o `ScanViewModel`.
