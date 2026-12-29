Primeira versão da app Android do [Multi-Monitor Player](https://github.com/tiagoventura7/multi-monitor-player).

- **Encontra sozinha** os computadores da rede com o servidor web do player ligado, e abre a interface ao tocar num deles.
- Procura pelo anúncio mDNS (qualquer porta) e percorre a rede local na porta 8080. Para outras redes há **Introduzir endereço**.
- Se o servidor tiver chave, pede-a uma vez e guarda-a.
- Ecrã sempre ligado enquanto a interface está aberta. Se a página não abrir por falta de ligação, tenta de novo sozinha.
- Em português, e em inglês nos telemóveis noutros idiomas.

**Instalar:** descarregar o ficheiro `.apk` e abri-lo no telemóvel ou tablet. Precisa de Android 8 ou superior.

**Antes de abrir:** no computador, em «Servidor web», ligar o web server e aceitar o pedido da firewall.

Testada num emulador Android 14 com um player simulado; falta a confirmação em telemóveis reais.
