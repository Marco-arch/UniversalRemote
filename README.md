# Controle Fire TV — Android

Prova de conexão para uso pessoal, em Kotlin e Jetpack Compose. Descobre Fire TVs na rede Wi-Fi, tenta pareamento por PIN sem ADB e oferece setas e OK para validar comandos no aparelho real.

**Experimental:** não há modelo de Fire TV validado fisicamente neste projeto ainda. Encontrar um aparelho ou receber HTTP 200 não comprova que ele executou um comando. O app só mostra “Funcionamento confirmado” após o usuário testar e confirmar na TV.

## Instalar e testar

1. Copie `app/build/outputs/apk/debug/app-debug.apk` para o celular Android 8.0 ou superior.
2. Abra o APK e permita a instalação por essa fonte quando o Android solicitar. É uma compilação de teste assinada com chave de depuração.
3. Coloque o celular e o Fire TV na mesma rede Wi-Fi. Deixe a TV na entrada HDMI do Fire TV e mantenha o aparelho acordado.
4. Abra **Controle Fire TV → Buscar Fire TV** e selecione o dispositivo encontrado.
5. Digite no celular o PIN exibido na TV. Se o PIN expirar, toque no aparelho novamente para solicitar outro.
6. Teste as setas e o OK. Toque em **Sim, a TV respondeu** somente depois de observar a resposta real.
7. Para validar a reconexão, feche o app, abra novamente, busque e selecione o mesmo aparelho. O token salvo será usado; teste outro comando.

Não é necessário ativar depuração ou instalar nada no Fire TV. Não há conta, anúncios, backend ou envio de telemetria.

## Limitações desta entrega

- A descoberta usa SSDP/DIAL IPv4 em redes privadas. Redes que bloqueiam multicast, isolamento de clientes, VPNs ou aparelhos que não anunciam DIAL podem impedir a descoberta. A ausência de resposta não significa necessariamente incompatibilidade.
- Identificação usa os dados anunciados pelo aparelho, sem tabela fixa de modelos. Modelo e sistema podem ficar desconhecidos; não são inventados a partir do nome.
- O transporte experimental usa o serviço HTTPS local na porta 8080. Sua presença depende do modelo/firmware. Não é uma API pública com compatibilidade garantida pela Amazon.
- Não há controle completo, voz, volume ou energia nesta etapa. Voltar, início, menu e reprodução aguardam a validação da conexão real, como definido no plano.
- Se o dispositivo não oferecer o serviço esperado, o app explica a limitação. Não há fallback automático para ADB.

## Compilar e verificar

Requer JDK 21, Android SDK Platform 36 e acesso aos repositórios Google/Maven Central. Configure `sdk.dir` no arquivo local não versionado `local.properties`, ou use `ANDROID_HOME`.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

O Gradle Wrapper fixa o Gradle 9.6.1. AGP 9.2.1 fornece suporte Kotlin integrado; o compilador Compose usa 2.2.10. As bibliotecas de UI usam versões estáveis.

## Organização

- `core`: contratos de descoberta/pareamento/comandos/credenciais, identificação, deduplicação e estados da prova.
- `network`: descoberta Wi-Fi, descritores DIAL, protocolo por PIN e transporte local.
- `storage`: token e identidade do certificado cifrados com AES-GCM e chave Android Keystore, vinculados ao ID do dispositivo.
- `MainActivity` / `RemoteViewModel`: interface em português e ciclo de conexão.

O transporte permite certificado local no primeiro pareamento (TOFU), fixa seu SHA-256 durante a verificação do PIN e o guarda junto com o token. Uma troca posterior de certificado bloqueia o envio de credenciais. Use uma rede de confiança no primeiro pareamento. Redirecionamentos HTTP/HTTPS e proxies estão desabilitados; descritores só são buscados no mesmo IPv4 privado que respondeu à descoberta. HTTP sem TLS é usado apenas para descritores e para iniciar o serviço DIAL do aparelho selecionado, sem token.

## Referências da investigação

- [Netflix DIAL reference](https://github.com/Netflix/dial-reference): descoberta SSDP/DIAL.
- [Amazon Fling para Android](https://developer.amazon.com/docs/fling/integrating-amazon-fling-into-your-android-app.html): descoberta e controle de mídia; não comprova controle geral da interface do Fire TV.
- [FireTVRest](https://github.com/SLC-Josh/FireTVRest): descrição independente do pareamento e comandos locais, relatada em Fire TV 4K Max de segunda geração. Foi usada como referência do protocolo, sem copiar implementação.
- [Permissões de rede local Android](https://developer.android.com/privacy-and-security/local-network-permission): o APK usa target 36, sem optar pela restrição experimental do Android 16. Para elevar o target a 37, revisar a permissão de rede local antes de publicar.

Veja `docs/VALIDATION.md` para os limites de validação e o roteiro de teste físico.
