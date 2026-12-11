# Validação

## Resultado da compilação entregue

- `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug`: **BUILD SUCCESSFUL**.
- **25 testes JVM aprovados**, sem falhas ou erros: 10 de descoberta, 10 de estados/conexão e 5 de protocolo/TLS.
- Android Lint: **0 erros, 15 avisos**. Permanecem recomendações de atualização de SDK/dependências, uso opcional de KTX e o aviso sobre TrustManager personalizado. O certificado local usa TOFU no primeiro pareamento e identidade fixa nas conexões seguintes; isso exige uma rede de confiança no primeiro uso.
- APK debug: `app/build/outputs/apk/debug/app-debug.apk`, 12.006.980 bytes, assinatura APK v2 verificada com `apksigner`.
- SHA-256: `1283C3E9BC21C99B2BC5149A1827CEA7150B86702FD24DEFC864996F687A15EC`.
- Relatórios locais: `app/build/reports/tests/testDebugUnitTest/index.html` e `app/build/reports/lint-results-debug.html`.

Esses resultados verificam a compilação, os testes simulados e a assinatura; não substituem o teste no aparelho real.

## Dispositivos físicos

**Nenhum modelo/versão foi testado fisicamente nesta implementação.** O ambiente de desenvolvimento não fornece acesso confirmado a um Fire TV nem a um celular Android de teste. Não foi feita varredura da rede do computador para inferir a presença do aparelho do usuário.

O relato externo de funcionamento no 4K Max de segunda geração é uma referência de investigação, não uma validação deste APK. Compatibilidade com Fire OS ou Vega OS específicos permanece não confirmada.

## Cobertura automatizada

- SSDP válido, cabeçalhos sem distinção entre maiúsculas/minúsculas e respostas de outros serviços.
- Descritor com modelo, sem modelo, sem ID e sem versão de sistema.
- Filtro de fabricante/identidade; deduplicação por ID ou IP e mudança de endereço.
- Rejeição de XML com entidades externas, respostas grandes e locais que apontam para outro IP.
- Busca vazia, Wi-Fi indisponível, erro de timeout, conexão perdida, método incompatível e operações concorrentes.
- PIN inválido/recusado, nova tentativa, token persistido/revogado, reconexão e remoção de pareamento.
- Formato de requisições de pareamento/comandos com transporte simulado e categorias de erros HTTP.
- Validação de certificado com identidade fixa e rejeição de certificado alterado.
- Nenhuma confirmação de funcionamento automática: exige comando enviado e confirmação do usuário.

Os testes JVM usam dispositivos e respostas simuladas. Eles não confirmam descoberta multicast no Android, exibição real do PIN, execução de comandos, funcionamento do Keystore no celular ou renderização em aparelhos físicos.

## Roteiro físico obrigatório

Registrar cada execução, sem colocar PIN ou token no relatório:

| Campo | Resultado |
| --- | --- |
| Data / versão do APK | Pendente |
| Modelo do celular / Android | Pendente |
| Modelo anunciado do Fire TV | Pendente |
| Sistema e versão, se disponíveis | Pendente |
| Descoberta, incluindo mais de um aparelho | Pendente |
| PIN exibido e aceito | Pendente |
| PIN incorreto / expirado e nova tentativa | Pendente |
| Cima, baixo, esquerda, direita e OK observados na TV | Pendente |
| Fechar/reabrir e testar com token salvo | Pendente |
| Wi-Fi desligado / mudança de rede / aparelho ausente | Pendente |
| Esquecer e parear novamente | Pendente |
| Modelo sem serviço compatível | Pendente |

Somente após a prova física bem-sucedida, implementar e testar voltar, início, menu e reprodução. Se a conexão sem ADB não funcionar, registrar a fase que falhou e revisar a conexão com o usuário antes de expandir o controle.
