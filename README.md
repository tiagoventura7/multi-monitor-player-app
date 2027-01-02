# Multi-Monitor Player · App Android

Encontra sozinha os computadores da rede que têm a interface web do [Multi-Monitor Player](https://github.com/tiagoventura7/multi-monitor-player) ligada. Toca-se num computador e a interface abre dentro da app.

## Usar

1. No computador, em **Servidor web**, ligar o web server (e aceitar o pedido da firewall).
2. Ligar o telemóvel ou tablet à mesma rede.
3. Abrir a app e tocar no computador.

Precisa de Android 8 ou superior.

## Como encontra os computadores

- **mDNS**: o anúncio que o player faz na rede, em qualquer porta.
- **Varrimento da rede local** na porta 8080, para quando o Wi-Fi ou a firewall não deixam passar o mDNS.
- **Endereços já conhecidos**, confirmados ao abrir a app.

A lista atualiza-se sozinha. Um computador noutra rede (outra VLAN, por exemplo) abre-se com **Introduzir endereço**.

## O que mais faz

- Funciona em redes Wi-Fi sem Internet, mesmo com os dados móveis ligados.
- As «Basic Settings» do player abrem logo, sem password. Só as «Advanced Settings» a pedem, na própria página.
- Envio de ficheiros para o player, como no browser.
- Ecrã sempre ligado enquanto a interface está aberta. Se a página não abrir por falta de ligação, tenta de novo sozinha.
- Em português, e em inglês nos telemóveis noutros idiomas.

## Compilar

`./gradlew assembleRelease`. O GitHub Actions compila e testa num emulador a cada alteração; o APK fica nos artefactos da execução. A chave em `app/beta.keystore` é só de testes.
