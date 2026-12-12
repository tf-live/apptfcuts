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
| Preview e PGM na tela | Vídeo ao vivo por SRT (veja o aviso de atraso abaixo). |
| Áudio | Medidor do Master e um medidor em cada botão de input. Aviso de MUDO. |
| Status | Etiquetas acesas quando ligadas no vMix: **● REC**, **EXTERNAL**, **FULLSCREEN**, **STREAM** e **FTB**. |
| Vertical e horizontal | O layout muda sozinho conforme a posição do aparelho (celular ou tablet). |

## Atraso: o que é instantâneo e o que não é

- **Os cortes são instantâneos.** Vão por uma conexão TCP direta com a API do vMix (porta 8099), sem esperar o vídeo.
  O app mostra o tempo medido do último corte (⏱ em ms, até o tally voltar do vMix).
- **O vídeo do Preview/PGM é só para acompanhar** e tem de uns **0,5 a 1 segundo** de atraso (codificar no vMix,
  rede, decodificar no celular). Isso é normal para qualquer vídeo por Wi-Fi. Por isso a decisão de cortar nunca
  deve depender da imagem do app, e sim do que você vê na sua mesa/multiview.
- O quadro do **PGM e do Preview mostra o nome do input** (vindo do tally, que é rápido) mesmo sem vídeo.

---

## 1. Preparar o vMix (uma vez só)

Confira também no manual oficial do vMix 30 (em inglês): *SRT*, *Settings > Outputs* e *Web Controller*.

**a) API de controle (obrigatório).** Deixe o **Web Controller ligado** (é o padrão): *Settings > Web Controller*.
A TCP API usa a porta fixa **8099**, não dá para mudar.
Se você colocou senha no Web Controller e o app não conectar, teste deixar a senha em branco ou liberar as páginas
da lista "sem login". A opção "Restrict access to LAN only" (ligada por padrão) não atrapalha, o app usa a rede local.

**b) Vídeo do PGM (opcional, mas é o que mostra a imagem).**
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

**c) Vídeo do Preview.** As saídas **Output 2 a 8** existem no vMix 4K ou superior (o Pro tem).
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

1. Envie estes arquivos para o repositório **`tf-live/apptfcuts`** (na raiz, com a pasta `.github`).
2. Ao enviar para o `main`, a ação **"Gerar APK"** compila sozinha (leva alguns minutos). Também dá para rodar
   à mão em *Actions > Gerar APK > Run workflow*.
3. O APK aparece em **Releases** (`TF vMix Cut - build N`). Baixe pelo celular:
   - **`TF-vMix-Cut.apk`**: versão completa, com o vídeo do Preview e do PGM.
   - **`TF-vMix-Cut-lite.apk`**: versão sem vídeo (só controle), plano B se a completa não compilar.
4. Instale (o Android pede para permitir "fontes desconhecidas" na primeira vez).
5. A chave de assinatura é fixa, então cada versão nova **instala por cima** da anterior, sem desinstalar.

**Se a compilação falhar**, o próprio fluxo abre uma **Issue** no repositório com os erros e o fim do log. É só
mandar para a Claudia corrigir. As duas versões (completa e lite) são compiladas separadas: se só a completa falhar,
a lite continua sendo publicada.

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
   medidor em cada botão, velocidade de leitura, usar sempre a rede Wi-Fi, tela cheia, portas e atraso do SRT.

## Problemas comuns

| Sintoma | O que fazer |
|---|---|
| "Nenhum vMix encontrado" | Mesma rede? Web Controller do vMix ligado? Firewall liberando TCP 8099? Digite o IP à mão. |
| Conecta e o vídeo fica em "sem sinal" | Output 1 e Output 2 com **SRT Listener** nas portas 9000 e 9001 (iguais às dos Ajustes)? UDP liberado no firewall? Codec H264? Resolução progressiva? |
| Imagem picotando | Aumente **Latency** (250) no vMix e nos Ajustes, e baixe o bitrate para ~1000 kbps. |
| Imagem atrasada demais | Reduza o **Latency** (60 a 120) e use **Keyframe Frequency** de 1 s. Em Wi-Fi ruim não dá para ser instantâneo. |
| Corte não faz nada | Veja se a bolinha está verde. Se estiver amarela, o app está reconectando e **recusa** o toque de propósito, para não cortar atrasado depois. |
| Inputs trocaram de lugar | Ligue "Identificar inputs pelo GUID" nos Ajustes. |

---

## Por dentro (para quem mexer no código)

```
app/src/main/java/br/com/tfeventos/vmixcut/
  core/   cliente da TCP API, leitor do XML, descoberta na rede, tally, medidores   (Kotlin puro, testado)
  data/   ajustes salvos
  net/    redes locais e "usar sempre o Wi-Fi"
  ui/     telas em Jetpack Compose
app/src/video/   versão completa: monitor SRT com ExoPlayer (Media3) + srtdroid
app/src/lite/    versão sem vídeo
tools/
  mock_vmix.py            vMix de mentira (TCP 8099) para testar sem o vMix
  run_core_tests.sh       roda 80+ verificações do núcleo contra o vMix de mentira
  check_ui_compile.sh     compila as telas contra "moldes" das bibliotecas (pega import esquecido)
```

- Os testes do núcleo precisam só de Java e do Gradle instalado: `tools/run_core_tests.sh`.
  O resultado no último ajuste foi **83 verificações, 0 falhas**, incluindo 60 cortes seguidos sem perder nenhum
  (mediana de ~1 ms no computador local), reconexão automática e leitura do XML em pedacinhos.
- As telas Compose e o vídeo SRT **só são compilados de verdade no GitHub Actions**; a checagem local
  (`tools/check_ui_compile.sh`) confere o nosso código, não a API real das bibliotecas.
- Versões: AGP 8.11.1, Kotlin 2.2.20, Gradle 8.14.3, Compose BOM 2025.09.00, Media3 1.8.0, srtdroid 1.9.3
  (as mesmas do app de exemplo do autor da biblioteca, que funciona).

## Fase 2 (ideias)

- Vídeo por **OMT** (preferido por você por ser mais fluido) ou **NDI**, no lugar do SRT.
  Exige a biblioteca nativa de cada um no Android e um build à parte.
- Atalhos extras (replay, títulos, playlist), múltiplas páginas de botões, tally nas câmeras.

## Créditos e licenças

- `SrtDataSource` é baseado no app de exemplo **srtplayer** de Thibault B. (Apache License 2.0).
- Bibliotecas: **srtdroid** (Thibault B.), **Media3/ExoPlayer** (Google, Apache 2.0), **Jetpack Compose** (Google).
- vMix é marca da StudioCoast. Este app não é afiliado a eles.
