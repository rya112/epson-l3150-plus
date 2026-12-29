# Protocolo de impressão

[English](PROTOCOL.md)

Notas sobre os dados ESC/P-R aceitos pela L3150. Foram obtidas observando a saída do driver Linux empacotado (1.7.17) para documentos nossos. Nenhum código-fonte do driver foi usado ou copiado, e as contribuições também não devem incluí-lo.

Os dados vão sem alteração para a porta TCP 9100 ou para a interface USB de impressora.

## Estrutura

1. Prefixo: sai do modo de pacotes, reinicia a impressora, envia o bloco `REMOTE1` (`TI`, `JS`, `JH`, `HD`, `PP`) e entra no modo `ESCPR`.
2. `setq` e `setj`, uma vez por trabalho.
3. Para cada página: `sttp`, `setn`, qualquer quantidade de `dsnd`, `endp`.
4. `endj`, reinício e um bloco `REMOTE1` final com `JE`.

Cada comando é formado por `ESC`, uma letra de grupo, o tamanho do conteúdo em 32 bits **little endian**, um nome de 4 letras e o conteúdo. Os valores dentro do conteúdo são **big endian**.

Um trabalho cortado no meio de uma página deixou a folha presa em uma L3150 real, que continuou ocupada e não imprimiu o trabalho seguinte. Para cancelar, o app encerra a página e o trabalho (`endp`, `endj` e o bloco final). Confirmado por Wi-Fi com um trabalho de uma página: a impressora soltou a folha, fechou a conexão e imprimiu o trabalho seguinte. O fim espera atrás dos dados já entregues, então isso levou 50 segundos em uma conexão de uns 5 KB/s.

## Comandos

| Comando | Conteúdo |
| --- | --- |
| `q setq` | papel, qualidade (0 rascunho, 1 padrão, 2 alta), tons de cinza (0/1), brilho, contraste, saturação (bytes com sinal), tipo de paleta, tamanho da paleta (16 bits) |
| `j setj` | largura e altura do papel (32 bits cada), margens superior e esquerda (16 bits cada), largura e altura imprimíveis (32 bits cada), resolução (0 = 360 dpi), sentido da cabeça (0 = nos dois sentidos, 1 = em um só; este confirmado em uma impressora) |
| `p sttp` | vazio |
| `p setn` | 1 quando há mais páginas, 0 na última |
| `d dsnd` | deslocamento x, linha (16 bits cada), compressão (0/1), tamanho dos dados (16 bits), dados |
| `p endp` | 0 |
| `j endj` | vazio |

Os pixels são RGB de 8 bits. Linhas brancas são omitidas, e uma página sem linhas passa em branco.

## Compressão

Trabalha com pixels inteiros. Um byte de controle `n` menor que 128 é seguido por `n + 1` pixels literais. A partir de 128, o próximo pixel é repetido `257 - n` vezes. Linhas que não diminuiriam vão sem compressão.

## Brilho e contraste

Testados por Wi-Fi em uma L3150 real, com papel A4 comum, qualidade padrão e cores: -50 e 50 têm efeito visível nos dois campos, cada um comparado com 0. Brilho positivo imprime mais claro. Os dois também funcionam em tons de cinza.

## Manutenção

Comandos do bloco `REMOTE1`, enviados como um trabalho sem páginas: sair do modo de pacotes, reinício, `REMOTE1` com o comando, reinício e um `REMOTE1` final com `JE`. Estão descritos na [documentação do Gimp-Print](https://gimp-print.sourceforge.io/reference-html/x952.html) e foram confirmados por Wi-Fi em uma L3150 real.

| Comando | Conteúdo | Efeito |
| --- | --- | --- |
| `NC` | `00 00` | Imprime o teste dos jatos |
| `CH` | `00 00` | Limpa a cabeça de impressão inteira. A luz do botão ligar pisca enquanto isso, mas o estado volta a livre em menos de um segundo |

Nenhum comando documentado foi encontrado para a Limpeza intensa.

## Estado

Lido por Wi-Fi com SNMP versão 1 (porta UDP 161, comunidade `public`), e observado em uma L3150 real com o firmware 01.39.VD09P1.

| Situação | `hrPrinterStatus.1` | `hrPrinterDetectedErrorState.1` |
| --- | --- | --- |
| Disponível | 3 | `00` |
| Imprimindo | 4 | `00` |
| Sem papel | 1 | `42` (sem papel, fora de operação) |

Pela RFC 2790, um atolamento liga o bit `04` do segundo valor e uma tampa aberta liga o bit `08`. O app segue essa regra, mas nenhum dos dois foi visto em uma L3150 real.

É comum perder respostas durante a impressão. A impressora fecha a conexão na porta 9100 quando termina de ler o trabalho inteiro.

### USB

Dois pedidos da classe USB de impressoras, confirmados em uma L3150 real:

| Pedido | Resultado |
| --- | --- |
| `GET_PORT_STATUS` | `18` com papel, `30` sem papel. Não informa se a impressora está imprimindo |
| `SOFT_RESET` | A impressora descarta o trabalho que estava recebendo. Enviado quando ela não recebe o fim de um trabalho cancelado, como na falta de papel. O trabalho seguinte foi aceito sem religar a impressora |

## Digitalização

Por Wi-Fi, a L3150 digitaliza com o WS-Scan, um protocolo público da Microsoft: mensagens SOAP enviadas para `/WDP/SCAN` na porta 80. Observado em uma L3150 real com firmware 01.39.VD09P1, em digitalizações nossas.

1. `GetScannerElements` com `ScannerStatus` informa se o scanner está livre (`Idle`).
2. `CreateScanJob` inicia uma digitalização e devolve `JobId` e `JobToken`.
3. `RetrieveImage` responde com uma mensagem em partes. Uma delas é a imagem.

| Ajuste | Valores |
| --- | --- |
| Área | Até 8500 x 11700 milésimos de polegada, o vidro inteiro |
| Cor | `RGB24`, `Grayscale8`, `BlackAndWhite1` |
| Resolução | 100 ou 300 dpi |
| Formato | `exif` (JPEG) ou `tiff-single-uncompressed` |

- Para cancelar, feche a conexão do `RetrieveImage` ou envie `CancelJob`. Qualquer um dos dois liberou o scanner em cerca de 2 segundos.
- Um trabalho cuja imagem nunca é pedida mantém o scanner ocupado por até um minuto.
- Uma `ScanRegion` menor, também com deslocamento, foi aceita a 300 dpi. Uma área de 4 x 6 polegadas levou de 19 a 25 segundos, contra 30 a 39 no vidro inteiro. A altura foi arredondada para um múltiplo de 16 pixels. O app digitaliza o vidro inteiro e recorta a imagem.
- A porta 80 costuma ignorar as primeiras tentativas de conexão.
- O eSCL, outro protocolo comum, responde com erro.

## Não confirmado

- **Digitalização** em preto e branco, em TIFF, com brilho e contraste, por USB ou durante uma impressão.
- **Brilho e contraste** além de -50 a 50, e em papel fotográfico.
- **Encerrar um trabalho antes do fim** por Wi-Fi quando a impressora não tem espaço para receber o fim. No único teste sem papel, ela recebeu o fim, imprimiu o que tinha depois de receber papel e ficou livre.
- **Atolamento e tampa aberta** no estado.
- **Comandos de manutenção** por USB.
- **Rascunho em papel comum:** o valor 0 só apareceu com papel fotográfico.

Se você testar isso em uma impressora real, abra uma issue com o resultado.
