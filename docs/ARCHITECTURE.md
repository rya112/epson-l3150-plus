# Architecture

[Português](ARCHITECTURE.pt-BR.md)

`core` knows nothing about Android. `app` and `cli` depend on it, never the other way round.

## From file to paper

1. `DocumentLoader` copies the shared file to private storage and opens it as a `DocumentSource`.
2. `SheetPlanner.sheets` places pages on sheets (one side, two sides, booklet).
3. `SheetPlanner.passes` splits the sheets into passes: everything printed without touching the paper.
4. `PrintEngine` runs one pass at a time and publishes a `PrintState`.
5. `PrintJob` asks a `SideRenderer` for strips of 1024 rows, and `EscprWriter` encodes them.
6. A `PrinterSession` (Wi-Fi or USB) carries the bytes.

## From glass to file

1. `ScanTask` finds the printer on the Wi-Fi and waits until the scanner is free.
2. `WsScanner` starts the scan and receives a JPEG.
3. `ScanStore` keeps each page in a private file, so that they survive the end of the process.
4. `ScanFiles` saves or shares the pages, and `ImagePdf` puts the same JPEGs in a PDF. A turned page is only compressed again when it is kept as JPEG, and a cropped one always, so that nothing outside the crop is left in the file.

## Decisions

- **The engine outlives the screens.** It belongs to `PlusApp`, and `PrintService` keeps the process alive during a job.
- **Data is never resent automatically.** The printer buffers pages, so the app cannot know what came out. After a failure, the user says how many sheets are good.
- **The user confirms that the paper is out.** The end of the data is not the end of the printing. Over Wi-Fi the engine also reads the printer's status, but only to inform: a missing answer changes nothing.
- **An open job is saved before each step**, by `JobFile`, so that it survives the end of the process. The position is written before the data leaves, and removed if it cannot be written: an old one would print sheets twice. When the app opens again, the user chooses to continue or discard, and the engine goes back to waiting for an answer.
- **Pages are painted in strips**, so a full page (about 48 MB) never sits in memory.
- **`PrintEngine` receives its connection, renderer and system services**, which lets the tests run without a device or a printer.
- **A scan is never started twice by itself.** Only connecting and reading the status are repeated.
- **The first screen only reads the status over Wi-Fi**, and only while it is visible. Over USB that would open a connection that a job may need.
- **Wi-Fi is requested explicitly**, because Android may prefer mobile data when the Wi-Fi has no internet.

## Known limits

- `MainViewModel` holds the state of every setup screen. The scanner has its own, `ScanViewModel`.
