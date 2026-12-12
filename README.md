# TF vMix Cut

App Android que funciona como um **painel estilo Stream Deck para o vMix**: acha o vMix na rede, lista os inputs,
corta entre eles com um toque, mostra **Preview e PGM**, o **áudio**, ativa **overlays** e mostra o status de
**REC, EXTERNAL, FULLSCREEN** (e STREAM).

Feito pela TF Eventos. Mesmo esquema do TF Instante Live: o APK sai pronto pelo GitHub Actions.

---

## O que ele faz

| Recurso | Como |
|---|---|
| Achar o vMix | Varre a rede Wi-Fi/cabo procurando a porta 8099. Ou você digita o IP. Lembra do último e reconecta sozinho. |
| Lista de inputs | Vem do próprio vMix (nomes e ordem). Botões se ajustam ao tamanho da tela, com paginação se não couber. |
| Corte rápido | **CORTE**: tocou no input, foi para o PGM (`CutDirect`). Dispara no instante em que o dedo encosta. |
| Preview | **PREVIEW**: toque põe o input no Preview. Botões **CUT** e **AUTO** (fade) fazem a troca. |
| Overlays | **OVERLAY**: escolhe o canal (1 a 4) e toca no input para ligar/desligar. **TIRAR** e **LIMPAR**. |
| Preview e PGM na tela | Vídeo ao vivo por **OMT** (o app acha as saídas sozinho) ou por **SRT**, à sua escolha em ⚙ → Vídeo. Veja o aviso de atraso abaixo. |
| Áudio | Medidor do Master e um medidor em cada botão de input. Aviso de MUDO. |
| Status | Etiquetas acesas quando ligadas no vMix: **● REC**, **EXTERNAL**, **FULLSCREEN**, **STREAM** e **FTB**. |
| Vertical e horizontal | O layout muda sozinho conforme a posição do aparelho (celular ou tablet). |

## Atraso: o que é instantâneo e o que não é

- **Os cortes são instantâneos.** Vão por uma conexão TCP direta com a API do vMix (porta 8099), sem esperar o vídeo.
  O app mostra o tempo medido do último corte (⏱ em ms, até o tally voltar do vMix).
- **O vídeo do Preview/PGM é só para acompanhar.** No **SRT** tem de uns **0,5 a 1 segundo** de atraso (codificar no
  vMix, rede, decodificar no celular). No **OMT** o atraso é bem menor (o quadro chega e é desenhado, sem fila), mas a
  qualidade depende da rede (veja abaixo). Por isso a decisão de cortar nunca deve depender da imagem do app,
  e sim do que você vê na sua mesa/multiview.
- O quadro do **PGM e do Preview mostra o nome do input** (vindo do tally, que é rápido) mesmo sem vídeo.

---

## 1. Preparar o vMix (uma vez só)

Confira também no manual oficial do vMix 30 (em inglês): *SRT*, *Settings > Outputs* e *Web Controller*.

**a) API de controle (obrigatório).** Deixe o **Web Controller ligado** (é o padrão): *Settings > Web Controller*.
A TCP API usa a porta fixa **8099**, não dá para mudar.
Se você colocou senha no Web Controller e o app não conectar, teste deixar a senha em branco ou liberar as páginas
da lista "sem login". A opção "Restrict access to LAN only" (ligada por padrão) não atrapalha, o app usa a rede local.

**b1) Vídeo por OMT (recomendado; precisa do vMix 29 ou mais novo).**
*Settings > Outputs*: na linha do **Output 1** (fonte **Output**/PGM) ligue o botão **OMT**; na linha do **Output 2**
(fonte **Preview**) ligue também o **OMT**. O vMix passa a anunciar as saídas na rede (algo como
`PC (vMix - Output 1)`) e o app as encontra sozinho. No app: ⚙ → **Vídeo** → **OMT**.

| Qualidade (⚙ → Vídeo) | O que chega | Peso na rede (1080p30, por quadro de vídeo) |
|---|---|---|
| **Prévia** (padrão) | miniatura de 1/8 do tamanho (240×135 num vídeo Full HD) | quase nada |
| Baixa | quadro inteiro, muito comprimido | cerca de 43 Mbps |
| Média | quadro inteiro | cerca de 100 Mbps |
| Alta | quadro inteiro | cerca de 130 Mbps |

(valores do manual do vMix; em 1080p60 são o dobro; PGM + Preview ligados juntos somam os dois). Em Wi-Fi de
celular, **Prévia** é a escolha segura: é fluida e leve, mas a imagem é pequena e suave, boa para saber o que está no ar.
Quadro inteiro só com rede excelente e celular rápido (o app jogou fora quadros antigos para manter o atraso baixo).
**Firewall do Windows:** libere **TCP 6400 a 6600** (os vídeos) e **UDP 5353** (o anúncio na rede, mDNS).
Se o anúncio não chegar (rede que bloqueia mDNS), o app também bate nas portas 6400–6600 do computador do vMix.
Quando ele acha as saídas só pela porta (sem nome), assume que a de menor porta é o PGM; se o vídeo aparecer trocado,
use **Trocar PGM e Preview** nos Ajustes (ou digite as portas à mão).

**b) Vídeo do PGM por SRT (opcional; plano B do OMT).**
*Settings > Outputs* e clique na **engrenagem** ao lado de **Output 1**:

- **Enable SRT**: marcado
- **Type**: **Listener** (o vMix fica esperando; o celular é quem liga)
- **Port**: **9000**
- **Latency**: **120** (mesmo valor do app; se o Wi-Fi do evento for ruim, use 250 nos dois)
- **Quality** (engrenagem): **Video Codec H264**, **Video Bitrate** ~**1500** kbps,
  **Keyframe Frequency** **1** segundo, **Resolution** **640x360** ou **854x480** (só progressivo).
  Áudio pode ficar baixo (o app não toca o som).
- **Use Hardware Encoder**: **desmarcado** nesses dois monitores. Placas GeForce têm limite de codificações ao
  mesmo tempo (conta junto com Stream e Record) e em 640x360 o processador dá conta de sobra.
- **Alpha Channel**: **None**.

**c) Vídeo do Preview (SRT).** As saídas **Output 2 a 8** existem no vMix 4K ou superior (o Pro tem).
Em *Settings > Outputs*, na linha de **Output 2**, troque a fonte (a lista ao lado do nome) para **Preview**,
clique na engrenagem e repita o item (b), mas com **Port 9001**.

**d) Firewall do Windows.** Se o Windows perguntar sobre o firewall ao ligar o SRT, permita na **rede privada**.
Se o app não conectar, libere **TCP 8099** e **UDP 9000 e 9001** (entrada) no computador do vMix.

**e) Rede.** O computador do vMix e o celular precisam estar **na mesma rede** (Wi-Fi ou cabo). Dados móveis não servem.
O app força o uso do Wi-Fi mesmo se ele não tiver internet.

> Os nomes acima seguem o manual do vMix 30. Se algum rótulo estiver diferente na sua versão (30.0.0.39), o caminho é
> sempre: *Settings > Outputs > engrenagem da saída > SRT (Listener)*.

---

## 2. Gerar o APK pelo GitHub (igual ao TF Instante Live)

1. Envie estes arquivos para o repositório **`tf-live/apptfcuts`** (na raiz: a pasta `app`, o arquivo
   `tools/build_native.sh`, mais `README.md`, `THIRD_PARTY_NOTICES.md` e `.gitignore`; o arquivo
   `.github/workflows/main.yml` você cola pelo editor do site, porque o envio pelo navegador não leva pastas que
   começam com ponto). O envio pelo navegador aceita no máximo 100 arquivos de cada vez.
2. Ao enviar para o `main`, a ação **"Gerar APK"** compila sozinha (leva alguns minutos). Também dá para rodar
   à mão em *Actions > Gerar APK > Run workflow*.
3. O APK aparece em **Releases** (`TF vMix Cut - build N`). Baixe pelo celular:
   - **`TF-vMix-Cut.apk`**: versão completa, com o vídeo do Preview e do PGM (**SRT e OMT**).
   - **`TF-vMix-Cut-lite.apk`**: versão sem vídeo (só controle), plano B se a completa não compilar.
   O texto da release diz quais motores de vídeo entraram nesse build.
4. Instale (o Android pede para permitir "fontes desconhecidas" na primeira vez).
5. A chave de assinatura é fixa, então cada versão nova **instala por cima** da anterior, sem desinstalar.

**Se a compilação falhar**, o próprio fluxo abre uma **Issue** no repositório com os erros e o fim do log. É só
mandar para a Claudia corrigir. O fluxo compila em etapas separadas: (1) a **lite**, que sempre sai; (2) o
**decodificador OMT** (código C++ da libvmx, compilado com o NDK que já vem no GitHub); (3) a **completa SRT + OMT**;
(4) se a (3) falhar, uma **completa só com SRT**. Assim, qualquer falha no OMT nunca tira o SRT nem o controle.

---

## 3. Usando

1. Abra o app. Ele procura o vMix na rede e lista os encontrados; toque no seu. Na primeira vez, se achar só um, conecta direto.
   Não achou? Digite o IP do computador e toque em **Conectar**. O Android 17 ou mais novo pode pedir permissão
   para acessar a rede local: **permita**.
2. A tela principal:
   - **Barra de cima:** bolinha de conexão, IP e versão do vMix (toque para trocar de vMix), tempo do último corte, **⚙**.
   - **Etiquetas de status:** **REC**, **EXTERNAL**, **FULLSCREEN**, **STREAM** acendem quando ligados no vMix.
   - **PRV** (verde) e **PGM** (vermelho): o vídeo (versão completa) ou o nome do input.
   - **ÁUDIO:** medidor estéreo do Master.
   - **CORTE / PREVIEW / OVERLAY:** o que o toque em um input faz. **CUT** e **AUTO** funcionam em qualquer modo.
   - **Grade de inputs:** borda **vermelha** = no PGM, **verde** = no Preview, **ciano com O1..O4** = em overlay.
3. **Overlay:** escolha o modo OVERLAY, escolha o canal (1 a 4) e toque no input para ligar ou desligar naquele canal.
   **TIRAR** tira o canal escolhido; **LIMPAR** desliga todos.
4. **Ajustes (⚙):** cortar ao encostar ou ao soltar, vibração, duração do AUTO, esconder inputs só de áudio,
   medidor em cada botão, intervalo de leitura, usar sempre a rede Wi-Fi (e Wi-Fi em baixo atraso), tela cheia,
   **tipo de vídeo (OMT ou SRT)**, qualidade e portas do OMT, portas e atraso do SRT, e o **Diagnóstico** da conexão
   (copiar/compartilhar, inclui o que o OMT achou e quantos quadros chegaram/foram mostrados).
5. **Perdeu o vMix de vista?** Se ficar uns 7 s sem conexão, o app procura sozinho na rede e, se achar um único vMix
   (por exemplo, o computador mudou de IP), passa a usar ele.

## Problemas comuns

| Sintoma | O que fazer |
|---|---|
| "Nenhum vMix encontrado" | Mesma rede? Firewall do Windows liberando TCP 8099? A busca testa todos os endereços da rede (a barra mostra o andamento) e tenta de novo, com mais paciência, se nada responder. Digite o IP à mão se preciso. |
| Conecta, mas "não consegui ler os inputs" | Toque no aviso vermelho (ou ⚙ → **Diagnóstico**) e use **Copiar** para mandar o registro. O app tenta ler pela TCP (porta 8099) e, se não vier, pela API web do vMix (porta 8088, Web Controller ligado). |
| Conexão cai e volta | O app só derruba quando **nenhum byte** chega por 8 s e aumenta sozinho o intervalo de leitura se a rede estiver lenta. Se continuar, aumente o intervalo em ⚙ (500 ms ou 1 s) e veja o Diagnóstico. |
| OMT: "procurando OMT…" ou "saída não encontrada" | No vMix, botão **OMT** ligado no Output 1 e no Output 2? Firewall do Windows com **TCP 6400–6600** e **UDP 5353**? O roteador não pode ter "isolamento de clientes". Toque em **Procurar OMT na rede agora** (⚙ → Vídeo): a lista mostra o que foi achado. Como último recurso, digite as portas. |
| OMT: o vídeo do PGM aparece no quadro do Preview | ⚙ → Vídeo → **Trocar PGM e Preview**. |
| OMT: imagem pequena e borrada | É a **Prévia** (miniatura de 1/8). Para mais qualidade escolha Baixa, Média ou Alta; precisa de rede forte. |
| OMT: engasga ou fica pulando | Volte para **Prévia** ou **Baixa**. O app descarta quadros antigos de propósito (prefere pular a atrasar). O Diagnóstico mostra quadros recebidos, mostrados e o tempo de decodificação. |
| O app fechou sozinho e voltou para SRT | O decodificador nativo do OMT pode ter travado: o app avisa e passa para SRT por segurança. Mande o Diagnóstico. |
| Conecta e o vídeo fica em "sem sinal" | (SRT) Output 1 e Output 2 com **SRT Listener** nas portas 9000 e 9001 (iguais às dos Ajustes)? UDP liberado no firewall? Codec H264? Resolução progressiva? |
| Imagem picotando | Aumente **Latency** (250) no vMix e nos Ajustes, e baixe o bitrate para ~1000 kbps. |
| Imagem atrasada demais | Reduza o **Latency** (60 a 120) e use **Keyframe Frequency** de 1 s. Em Wi-Fi ruim não dá para ser instantâneo. |
| Corte não faz nada | Veja se a bolinha está verde. Se estiver amarela, o app está reconectando e **recusa** o toque de propósito, para não cortar atrasado depois. |
| Inputs trocaram de lugar | Ligue "Identificar inputs pelo GUID" nos Ajustes. |

---

## Por dentro (para quem mexer no código)

```
app/src/main/java/br/com/tfeventos/vmixcut/
  core/   cliente da TCP API, leitor do XML, descoberta na rede, tally, medidores   (Kotlin puro, testado)
          + OMT: protocolo, receptor (OmtClient), sonda/varredura de portas e escolha PGM/Preview (OmtFinder)
  data/   ajustes salvos
  net/    redes locais e "usar sempre o Wi-Fi"
  ui/     telas em Jetpack Compose
  video/  fonte de vídeo (SRT ou OMT), trava de segurança do OMT, registro de estatísticas
app/src/video/   versão completa: SRT (ExoPlayer/Media3 + srtdroid) e a "fachada" que escolhe SRT ou OMT
app/src/lite/    versão sem vídeo
app/src/omtOn/   com OMT: decodificador nativo (cpp/vmx_jni.cpp + libvmx), tela, player e busca NSD (_omt._tcp)
app/src/omtOff/  sem OMT (peças vazias para o resto compilar igual)
tools/                    (no repositório só o build_native.sh é necessário; os scripts de teste abaixo ficam
                          com a Claudia, na máquina de desenvolvimento, e não precisam ser enviados)
  mock_vmix.py            vMix de mentira (TCP 8099) para testar sem o vMix
  run_core_tests.sh       roda 150+ verificações do núcleo contra o vMix de mentira (e variações: sem saudação,
                          XML grande/lento, tamanho contado errado, enxurrada de eventos, API web de reserva)
                          e 95 verificações do OMT contra um remetente OMT de mentira (dados picados, lixo,
                          quedas, quadro lento, varredura de portas, escolha PGM/Preview)
  run_native_test.sh      compila a ponte JNI do decodificador no computador (com um codec de mentira) e testa
                          de verdade o VmxDecoder.kt chamando o C++ (-Xcheck:jni)
  run_player_test.sh      ensaio de ponta a ponta do player OMT: remetente de mentira -> receptor -> player -> ponte
                          JNI -> "tela" que grava (pedidos na ordem certa, tamanhos, trocar resolução, lixo no
                          meio, esconder/mostrar, trava de segurança, PGM e Preview juntos)
  build_native.sh         compila a libvmx + a ponte JNI para Android arm64 (usado no GitHub Actions)
  check_ui_compile.sh     compila as telas contra "moldes" das bibliotecas (pega import esquecido);
                          FLAVOR=lite|video|full
```

- Os testes do núcleo precisam só de Java e do Gradle instalado: `tools/run_core_tests.sh`.
  O resultado no último ajuste foi **153 verificações do núcleo, 95 do OMT, 27 da ponte JNI e 46 do player, todas
  sem falhas**, incluindo 60 cortes seguidos sem perder nenhum (mediana de ~1 ms no computador local), reconexão
  automática e leitura do XML em pedacinhos.
- O leitor de XML (`MiniXml`) é feito à mão de propósito: roda igual no Android e no PC e aceita as esquisitices
  que o vMix pode trazer. O vMix se apresenta sozinho (`VERSION OK ...`) ao conectar; a busca na rede e o
  cliente entendem essa saudação.
- As telas Compose, o vídeo SRT e o **C++ da libvmx para Android** **só são compilados de verdade no GitHub Actions**;
  a checagem local (`tools/check_ui_compile.sh`) confere o nosso código, não a API real das bibliotecas, e o teste
  da ponte nativa usa um codec de mentira (não decodifica vídeo de verdade).
- O OMT recebe só **vídeo** (sem áudio) e fala só o codec **VMX1** do vMix. Cada quadro novo substitui o anterior
  (nada fica na fila), então o atraso fica mínimo; se o decodificador não der conta, o app pula quadros em vez de atrasar.
- Se o app fechar de repente com o OMT ligado, na próxima vez ele volta sozinho para SRT e avisa (trava de segurança).
- Versões: AGP 8.11.1, Kotlin 2.2.20, Gradle 8.14.3, Compose BOM 2025.09.00, Media3 1.8.0, srtdroid 1.9.3
  (as mesmas do app de exemplo do autor da biblioteca, que funciona).

## Fase 2 (ideias)

- **NDI** não está incluído: o SDK do NDI não tem versão livre para Android. O **OMT** (da mesma família de uso,
  gratuito e aberto) faz o papel dele.
- Áudio do OMT no celular, tally das câmeras, escolher outra saída do vMix para mostrar.
- Atalhos extras (replay, títulos, playlist), múltiplas páginas de botões, tally nas câmeras.

## Créditos e licenças

- `SrtDataSource` é baseado no app de exemplo **srtplayer** de Thibault B. (Apache License 2.0).
- **OMT (Open Media Transport)**: o decodificador de vídeo é a **libvmx** (© 2025 Open Media Transport Contributors,
  licença MIT, github.com/openmediatransport/libvmx), compilada para Android durante o build. O protocolo foi
  implementado a partir do PROTOCOL.md e do código de referência **libomtnet** (MIT). Veja `THIRD_PARTY_NOTICES.md`.
- Bibliotecas: **srtdroid** (Thibault B.), **Media3/ExoPlayer** (Google, Apache 2.0), **Jetpack Compose** (Google).
- vMix é marca da StudioCoast. Este app não é afiliado a eles.
