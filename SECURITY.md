# Security

Please report security problems in private: **Security > Report a vulnerability** in this repository. Only the latest version gets fixes.

What to expect from the app:

- It connects to private addresses only (`NetworkPrinter.isLocal`), and has no server or analytics.
- Print data is not encrypted on the local network, because port 9100 does not support it. Anyone on the same network could read it.
- Shared files are copied to private storage, limited to 500 MB, and deleted afterwards.

# Segurança

Relate problemas de segurança em particular: **Security > Report a vulnerability** neste repositório. Só a versão mais recente recebe correções.

O que esperar do app:

- Ele só se conecta a endereços privados (`NetworkPrinter.isLocal`) e não tem servidor nem coleta de dados.
- Os dados de impressão não são criptografados na rede local, porque a porta 9100 não oferece isso. Quem está na mesma rede poderia lê-los.
- Os arquivos compartilhados são copiados para o armazenamento privado, até 500 MB, e apagados depois.
