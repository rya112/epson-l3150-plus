# Print protocol

[Português](PROTOCOL.pt-BR.md)

Notes on the ESC/P-R stream accepted by the L3150. They were obtained by observing the output of the packaged Linux driver (1.7.17) for documents of our own. No driver source code was used or copied, so contributions must not include any either.

The stream goes unchanged to TCP port 9100 or to the USB printer interface.

## Structure

1. Prefix: leaves packet mode, resets the printer, sends the `REMOTE1` block (`TI`, `JS`, `JH`, `HD`, `PP`) and enters `ESCPR` mode.
2. `setq` and `setj`, once per job.
3. For each page: `sttp`, `setn`, any number of `dsnd`, `endp`.
4. `endj`, reset and a final `REMOTE1` block with `JE`.

Each command is `ESC`, a group letter, a **little-endian** 32-bit payload length, a 4-letter name and the payload. Values inside payloads are **big endian**.

A job cut in the middle of a page left the sheet inside a real L3150, which stayed busy and did not print the next job. To cancel, the app ends the page and the job (`endp`, `endj` and the final block). Confirmed over Wi-Fi with a one-page job: the printer let go of the sheet, closed the connection and printed the next job. The end waits behind the data already handed over, so this took 50 seconds on a connection of about 5 KB/s.

## Commands

| Command | Payload |
| --- | --- |
| `q setq` | media, quality (0 draft, 1 standard, 2 high), grayscale (0/1), brightness, contrast, saturation (signed bytes), palette type, palette size (16 bits) |
| `j setj` | paper width and height (32 bits each), top and left margins (16 bits each), printable width and height (32 bits each), resolution (0 = 360 dpi), head direction (0 = both ways, 1 = one way; the latter confirmed on a printer) |
| `p sttp` | empty |
| `p setn` | 1 when more pages follow, 0 on the last page |
| `d dsnd` | x offset, row (16 bits each), compression (0/1), data length (16 bits), data |
| `p endp` | 0 |
| `j endj` | empty |

Pixels are 8-bit RGB. White rows are left out, and a page without rows is fed blank.

## Compression

Works on whole pixels. A control byte `n` below 128 is followed by `n + 1` literal pixels. From 128 up, the next pixel is repeated `257 - n` times. Rows that would not shrink are sent uncompressed.

## Brightness and contrast

Tested over Wi-Fi on a real L3150 with plain A4 paper, standard quality and color: -50 and 50 have a visible effect in both fields, each compared with 0. Positive brightness prints lighter. They also work in shades of gray.

## Maintenance

Commands of the `REMOTE1` block, sent as a job without pages: leave packet mode, reset, `REMOTE1` with the command, reset and a final `REMOTE1` with `JE`. They are described in the [Gimp-Print documentation](https://gimp-print.sourceforge.io/reference-html/x952.html) and were confirmed over Wi-Fi on a real L3150.

| Command | Payload | Effect |
| --- | --- | --- |
| `NC` | `00 00` | Prints the nozzle check |
| `CH` | `00 00` | Cleans the whole print head. The power light flashes meanwhile, but the status goes back to idle within a second |

No documented command was found for Power Cleaning.

## Status

Read over Wi-Fi with SNMP version 1 (UDP port 161, community `public`), and observed on a real L3150 with firmware 01.39.VD09P1.

| Situation | `hrPrinterStatus.1` | `hrPrinterDetectedErrorState.1` |
| --- | --- | --- |
| Idle | 3 | `00` |
| Printing | 4 | `00` |
| Out of paper | 1 | `42` (no paper, offline) |

By RFC 2790, a jam sets bit `04` of the second value and an open cover sets bit `08`. The app follows it, but neither was seen on a real L3150.

Answers get lost often while printing. The printer closes the connection on port 9100 when it has read the whole job.

### USB

Two requests of the USB printer class, confirmed on a real L3150:

| Request | Result |
| --- | --- |
| `GET_PORT_STATUS` | `18` with paper, `30` without paper. It does not tell whether the printer is printing |
| `SOFT_RESET` | The printer drops the job it was receiving. Sent when it does not take the end of a cancelled job, as without paper. The next job was taken without turning the printer off |

## Scanning

Over Wi-Fi the L3150 scans with WS-Scan, a public protocol by Microsoft: SOAP messages sent to `/WDP/SCAN` on port 80. Observed on a real L3150 with firmware 01.39.VD09P1, for scans of our own.

1. `GetScannerElements` with `ScannerStatus` tells whether the scanner is `Idle`.
2. `CreateScanJob` starts a scan and returns `JobId` and `JobToken`.
3. `RetrieveImage` answers with a multipart message. One part is the image.

| Setting | Values |
| --- | --- |
| Area | Up to 8500 x 11700 thousandths of an inch, the whole glass |
| Color | `RGB24`, `Grayscale8`, `BlackAndWhite1` |
| Resolution | 100 or 300 dpi |
| Format | `exif` (JPEG) or `tiff-single-uncompressed` |

- To cancel, close the connection of `RetrieveImage` or send `CancelJob`. Either one freed the scanner in about 2 seconds.
- A job whose image is never requested keeps the scanner busy for up to a minute.
- A smaller `ScanRegion`, also with an offset, was accepted at 300 dpi. An area of 4 x 6 inches took 19 to 25 seconds, against 30 to 39 for the whole glass. The height was rounded to a multiple of 16 pixels. The app scans the whole glass and crops the image instead.
- Port 80 often ignores the first attempts to connect.
- eSCL, another common protocol, answers with an error.

## Not confirmed

- **Scanning** in black and white, as TIFF, with brightness and contrast, over USB, or while printing.
- **Brightness and contrast** beyond -50 to 50, and on photo paper.
- **Ending a job early** over Wi-Fi when the printer has no room for the end. In the one test without paper it took the end, printed what it had after paper was loaded, and was free again.
- **Jam and open cover** in the status.
- **Maintenance commands** over USB.
- **Draft on plain paper:** value 0 was only seen with photo paper.

If you test it on a real printer, please open an issue with the result.
