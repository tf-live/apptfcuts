# TF CuTs

(antes chamado **TF vMix Cut**; desde a v2.5 o nome é **TF CuTs**.)

App Android que funciona como um **painel estilo Stream Deck para o vMix**. Tem dois jeitos de controlar:

- **Modo Companion (padrão):** o app mostra as **32 teclas (8 × 4, como um Stream Deck XL) do Bitfocus Companion**,
  com as imagens e cores que o Companion desenha. Tocou na tecla, o Companion faz o que você programou nela.
- **Modo vMix direto:** o app acha o vMix na rede, lista os inputs e corta entre eles com um toque.

Nos dois modos ele ainda mostra **Preview e PGM** (vídeo), deixa **ouvir o áudio do PGM** no celular (dá para desligar),
mostra o medidor de áudio e o status de **REC, EXTERNAL, FULLSCREEN** (e STREAM), quando o vMix deixa o app ler essas
informações.

Feito pela TF Eventos. Mesmo esquema do TF Instante Live: o APK sai pronto pelo GitHub Actions.

---

## O que ele faz

| Recurso | Como |
|---|---|
| 32 teclas do Companion | **Modo Companion** (⚙ → Controle): as teclas aparecem como no Companion e o toque (encostar e soltar) vai para ele. Em pé, as teclas ficam em **4 × 8** (cada linha do Companion vira uma coluna) para ficarem maiores; deitado é 8 × 4. **Preview e PGM ficam numa faixa em cima das teclas** (nunca do lado, para o dedo não atrapalhar); o tamanho dessa faixa você escolhe em ⚙ → Vídeo (**Auto, Pequeno, Médio, Grande, Enorme**; no tablet o Auto já vem grande). |
| Achar o computador | Varre a rede Wi-Fi/cabo procurando o Companion (porta 16622) ou o vMix (porta 8099). Ou você digita o IP. Lembra do último e reconecta sozinho. |
| Lista de inputs (modo vMix direto) | Vem do próprio vMix (nomes e ordem). Botões se ajustam ao tamanho da tela, com paginação se não couber. |
| Corte rápido | **CORTE**: tocou no input, foi para o PGM (`CutDirect`). Dispara no instante em que o dedo encosta. |
| Preview | **PREVIEW**: toque põe o input no Preview. Botões **CUT** e **AUTO** (fade) fazem a troca. |
| Overlays | **OVERLAY**: escolhe o canal (1 a 4) e toca no input para ligar/desligar. **TIRAR** e **LIMPAR**. |
| Preview e PGM na tela | Vídeo ao vivo por **OMT** (o app acha as saídas sozinho) ou por **SRT**, à sua escolha em ⚙ → Vídeo. Veja o aviso de atraso abaixo. |
| Ouvir o PGM | O som do **PGM** toca no celular (**SRT e OMT**). Liga e desliga no botão de alto-falante (🔊 / 🔇, ao lado da ⚙) ou em ⚙ → Vídeo → **Ouvir o áudio do PGM**. Já vem ligado e a escolha fica salva. O Preview nunca toca som. |
| Áudio | Medidor do Master e um medidor em cada botão de input. Aviso de MUDO. |
| Status | Etiquetas acesas quando ligadas no vMix: **● REC**, **EXTERNAL**, **FULLSCREEN**, **STREAM** e **FTB**. |
| Vertical e horizontal | O layout muda sozinho conforme a posição do aparelho (celular ou tablet). Em **tela cheia** some o texto da barra de cima (IP e versão): ficam só a bolinha de conexão e os botões. **Ao girar, o Preview e o PGM não reiniciam:** a conexão de vídeo (SRT ou OMT) continua aberta e só a imagem muda para o quadro novo, sem "sem sinal" e sem travar. |

## Atraso: o que é instantâneo e o que não é

- **Os cortes são instantâneos.** Vão por uma conexão TCP direta com a API do vMix (porta 8099), sem esperar o vídeo.
  O app mostra o tempo medido do último corte (⏱ em ms, até o tally voltar do vMix).
- **O vídeo do Preview/PGM é só para acompanhar.** No **SRT** tem de uns **0,5 a 1 segundo** de atraso (codificar no
  vMix, rede, decodificar no celular). No **OMT** o atraso é bem menor (o quadro chega e é desenhado, sem fila), mas a
  qualidade depende da rede (veja abaixo). Por isso a decisão de cortar nunca deve depender da imagem do app,
  e sim do que você vê na sua mesa/multiview.
- O quadro do **PGM e do Preview mostra o nome do input** (vindo do tally, que é rápido) mesmo sem vídeo.
- **O som do PGM no celular também chega atrasado:** no **OMT** costuma ficar em torno de **0,1 a 0,15 s**; no **SRT**, uns
  **0,5 a 1 s** (o mesmo do vídeo, mais a fila de áudio do player). Por isso, **perto de microfones abertos** o som do
  celular pode voltar para eles (eco ou microfonia): desligue o som no app (🔇) ou use fone de ouvido.

---

## 0. Preparar o Companion (modo Companion)

O Companion (Bitfocus) roda no computador do vMix e já fala com o vMix. O app só mostra as teclas dele e avisa quando você
encosta e solta o dedo. Para isso o app se apresenta ao Companion como um painel remoto de 32 teclas (a **Satellite API**).

1. **Porta:** no Companion, confira em *Settings → Protocols → Satellite* (nas versões mais novas) a **Satellite Listen Port**,
   padrão **16622** (TCP). É a mesma porta que o app usa (⚙ → Controle → Porta).
2. **Rede:** o Companion precisa escutar na rede (interface **0.0.0.0**, e não só 127.0.0.1) na janelinha dele.
3. **Firewall do Windows:** libere a **TCP 16622** (entrada) no computador do Companion.
4. **No app:** ⚙ → **Controle** → **Companion (32 botões)** (já vem assim). Se o Companion estiver **no mesmo computador do
   vMix**, não precisa digitar nada: o app usa o IP do vMix. Se estiver em outro computador, digite o IP dele em
   ⚙ → Controle → **IP do Companion**.
5. **No Companion:** na aba **Surfaces** vai aparecer um painel chamado **"TF CuTs …"** (com o modelo do celular).
   Escolha a **página** que ele deve mostrar. As 32 teclas dessa página aparecem no app.

Dica: monte no Companion uma página só para o celular, com os cortes (um botão por câmera/input), CUT, AUTO, overlays etc.
O app mostra exatamente o que o Companion desenha, inclusive cores e o texto das teclas.

## 1. Preparar o vMix (uma vez só)

Confira também no manual oficial do vMix 30 (em inglês): *SRT*, *Settings > Outputs* e *Web Controller*.

**a) API de controle (só para o modo vMix direto, e para REC/EXTERNAL/áudio).** Deixe o **Web Controller ligado**
(é o padrão): *Settings > Web Controller*. A TCP API usa a porta fixa **8099**, não dá para mudar.
Se você colocou senha no Web Controller e o app não conectar, teste deixar a senha em branco ou liberar as páginas
da lista "sem login".

> **Atenção à opção "Restrict access to LAN only"** (ligada por padrão): ela só deixa entrar aparelhos de rede local
> **privada** (10.x.x.x, 172.16 a 172.31.x.x, 192.168.x.x). Se a sua rede usa outra faixa (por exemplo **172.167.x.x**, que
> é pública), o vMix trata o celular como "internet": **aceita a conexão na porta 8099 e a derruba na hora**, sem
> responder nada. O app mostra isso no **Diagnóstico → Testar a API do vMix**. Soluções: desligar essa opção no vMix
> (*Settings > Web Controller*) ou trocar a rede para uma faixa privada (192.168.x.x ou 10.x.x.x). No modo Companion
> o controle continua funcionando mesmo assim, porque quem fala com o vMix é o Companion, de dentro do computador.

**b1) Vídeo por OMT (recomendado; precisa do vMix 29 ou mais novo).**
*Settings > Outputs*: na linha do **Output 1** (fonte **Output**/PGM) ligue o botão **OMT**; na linha do **Output 2**
(fonte **Preview**) ligue também o **OMT**. O vMix passa a anunciar as saídas na rede (algo como
`PC (vMix - Output 1)`) e o app as encontra sozinho. No app: ⚙ → **Vídeo** → **OMT**.
O som sai junto pelo OMT; o app pede o áudio só da saída do PGM (a do Preview vai sem som).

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
  **Áudio:** deixe o áudio do vMix ligado no Output 1 (é o padrão) para poder ouvir o PGM no celular; o bitrate de áudio pode ser
  baixo. No Output 2 (Preview) o app nunca toca o som.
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
3. O APK aparece em **Releases** (`TF vMix Cut - build N`; esse nome e o dos arquivos vêm do arquivo do GitHub Actions e
   ainda são os antigos, só o app mudou de nome). Baixe pelo celular:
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

1. Abra o app. Ele procura o Companion (ou o vMix, no modo direto) na rede e lista os encontrados; toque no seu. Na primeira
   vez, se achar só um, conecta direto. Não achou? Digite o IP do computador e toque em **Conectar**. O Android 17 ou mais
   novo pode pedir permissão para acessar a rede local: **permita**.
2. A tela principal (modo Companion):
   - **Faixa de cima (deitado):** à esquerda, a bolinha de conexão com o IP e a versão do Companion (toque para trocar de
     computador); no meio, **PRV** (verde) e **PGM** (vermelho); à direita, o **alto-falante** e a **⚙**. Em pé, a bolinha e
     os botões ficam numa barra fina e o PRV e o PGM logo abaixo. O vídeo é da versão completa; na lite aparece o nome do input.
   - **Tamanho do vídeo:** em ⚙ → Vídeo → *Tamanho do Preview e do PGM*. **Auto** usa Médio no celular e Grande no tablet.
     Quanto maior o vídeo, menores ficam as teclas (o resto da tela é delas); com os quadros muito grandes some o texto do
     lado esquerdo e fica só a bolinha de conexão (e as etiquetas REC/EXTERNAL somem do lado direito). A imagem também aparece mais "estourada": o OMT em **Prévia** é uma
     miniatura e fica borrado quando ampliado; para nitidez use o **SRT** (854×480) ou o OMT em Baixa ou Média.
   - **Som do PGM:** toca no celular. O alto-falante liga e desliga (🔊 com anel verde = tocando, 🔇 = mudo). O volume é o de
     **mídia** do celular (as teclas de volume mexem nele). O Preview nunca toca som.
   - **Tela cheia** (⚙ → *Tela cheia*): some o texto de cima (IP e versão); ficam só a bolinha (verde = conectado), o
     alto-falante e a engrenagem.
   - **32 teclas:** exatamente as do Companion (imagem, cor, texto). Encostar manda "apertou", soltar manda "soltou".
     Em pé são 4 colunas × 8 linhas; deitado, 8 × 4. Em ⚙ → Controle dá para deixar 8 × 4 também em pé.
   - **REC / EXTERNAL / FULLSCREEN / STREAM e o áudio** só aparecem se o vMix deixar o app ler a API dele (veja a seção 1a).
3. A tela principal (modo **vMix direto**):
   - **Barra de cima:** bolinha de conexão, IP e versão do vMix (sem o texto em tela cheia), tempo do último corte,
     alto-falante do PGM, **⚙**.
   - **Etiquetas de status** (**REC**, **EXTERNAL**, **FULLSCREEN**, **STREAM**) e o **medidor de áudio** do Master.
   - **CORTE / PREVIEW / OVERLAY:** o que o toque em um input faz. **CUT** e **AUTO** funcionam em qualquer modo.
   - **Grade de inputs:** borda **vermelha** = no PGM, **verde** = no Preview, **ciano com O1..O4** = em overlay.
   - **Overlay:** escolha o modo OVERLAY, o canal (1 a 4) e toque no input para ligar ou desligar naquele canal.
     **TIRAR** tira o canal escolhido; **LIMPAR** desliga todos.
4. **Ajustes (⚙):** modo de controle (Companion ou vMix direto), IP e porta do Companion, grade 4 × 8 em pé, vibração,
   (modo direto: cortar ao encostar ou soltar, duração do AUTO, inputs de áudio, medidor em cada botão), intervalo de
   leitura, usar sempre a rede Wi-Fi (e Wi-Fi em baixo atraso), tela cheia, **tamanho do Preview e do PGM**, **ouvir o áudio do PGM**, **tipo de vídeo (OMT ou SRT)**, qualidade e
   portas do OMT, portas e atraso do SRT, e o **Diagnóstico** (copiar/compartilhar; inclui a conexão com o Companion,
   o **teste da API do vMix** e o que o OMT achou).
5. **Perdeu o computador de vista?** Se ficar uns 7 s sem conexão, o app procura sozinho na rede e, se achar um único
   Companion (ou vMix), por exemplo porque o computador mudou de IP, passa a usar ele.

## Problemas comuns

| Sintoma | O que fazer |
|---|---|
| "Sem conexão com o Companion" | Companion aberto? Porta certa (padrão 16622, em *Settings → Protocols → Satellite* do Companion)? Companion escutando na rede (0.0.0.0) e Firewall do Windows liberando a **TCP 16622**? O IP é o do computador do Companion (⚙ → Controle → IP do Companion; vazio = o mesmo do vMix)? O Diagnóstico mostra o motivo exato. |
| Conectou no Companion, mas as teclas não aparecem | Aba **Surfaces** do Companion: o painel **"TF CuTs …"** precisa estar numa **página** (escolha uma). Se mudou de celular, aparece outro painel. Depois de atualizar da v2.4 para a v2.5 é o mesmo painel com o nome novo; se sobrar um painel parado chamado **"TF vMix Cut …"**, pode apagá-lo. |
| O vMix aceita a conexão e derruba na hora (Diagnóstico: "o vMix derruba a conexão sozinho") | É uma regra do vMix para este aparelho, não um defeito do app: desligue **"Restrict access to LAN only"** em *Settings > Web Controller* (veja a seção 1a; muito comum quando a rede é 172.167.x.x), confira senha e segurança reforçada. No modo Companion o controle funciona mesmo assim. |
| "Nenhum vMix encontrado" | Mesma rede? Firewall do Windows liberando TCP 8099? A busca testa todos os endereços da rede (a barra mostra o andamento) e tenta de novo, com mais paciência, se nada responder. Digite o IP à mão se preciso. |
| Conecta, mas "não consegui ler os inputs" | Toque no aviso vermelho (ou ⚙ → **Diagnóstico**) e use **Copiar** para mandar o registro. O app tenta ler pela TCP (porta 8099) e, se não vier, pela API web do vMix (porta 8088, Web Controller ligado). |
| Conexão cai e volta | O app só derruba quando **nenhum byte** chega por 8 s e aumenta sozinho o intervalo de leitura se a rede estiver lenta. Se continuar, aumente o intervalo em ⚙ (500 ms ou 1 s) e veja o Diagnóstico. |
| OMT: "procurando OMT…" ou "saída não encontrada" | No vMix, botão **OMT** ligado no Output 1 e no Output 2? Firewall do Windows com **TCP 6400–6600** e **UDP 5353**? O roteador não pode ter "isolamento de clientes". Toque em **Procurar OMT na rede agora** (⚙ → Vídeo): a lista mostra o que foi achado. Como último recurso, digite as portas. |
| OMT: o vídeo do PGM aparece no quadro do Preview | ⚙ → Vídeo → **Trocar PGM e Preview**. |
| OMT: imagem pequena e borrada | É a **Prévia** (miniatura de 1/8). Para mais qualidade escolha Baixa, Média ou Alta; precisa de rede forte. |
| OMT: engasga ou fica pulando | Volte para **Prévia** ou **Baixa**. O app descarta quadros antigos de propósito (prefere pular a atrasar). O Diagnóstico mostra quadros recebidos, mostrados e o tempo de decodificação. |
| O app fechou sozinho e voltou para SRT | O decodificador nativo do OMT pode ter travado: o app avisa e passa para SRT por segurança. Mande o Diagnóstico. |
| Conecta e o vídeo fica em "sem sinal" | (SRT) Output 1 e Output 2 com **SRT Listener** nas portas 9000 e 9001 (iguais às dos Ajustes)? UDP liberado no firewall? Codec H264? Resolução progressiva? |
| Preview e PGM pequenos ou grandes demais | ⚙ → Vídeo → **Tamanho do Preview e do PGM** (só vale com o aparelho deitado). Maior = teclas menores. |
| Sem som do PGM no celular | O alto-falante (ao lado da ⚙) está em 🔊? O volume de **mídia** do celular está alto? A versão **lite** não tem vídeo nem som. (SRT) o Output 1 do vMix está com áudio? (OMT) o Diagnóstico mostra "áudio recebido=… Hz"? Se não aparecer, o vMix não está mandando som por essa saída. O Preview nunca toca som. |
| Som atrasado, com eco ou microfonia | É esperado: o som sai depois do ambiente (OMT ≈ 0,1 s, SRT ≈ 0,5 a 1 s). Perto de microfones abertos, desligue o som (🔇) ou use fone. |
| O som estala ou falha | Rede com perda: o app prefere pular um pedaço a atrasar. No Diagnóstico veja a linha "áudio" (faltas, descartes). No SRT, aumente o **Latency**; no OMT, use **Prévia** para sobrar rede. |
| Ao girar o aparelho o vídeo ainda cai ("sem sinal") | Deveria continuar (v2.4). Se cair, abra ⚙ → Diagnóstico e mande o texto: as linhas do vídeo dizem se o fluxo foi reaproveitado ("a tela foi refeita, o mesmo fluxo continua") ou encerrado ("sem tela há 2.0 s"). No SRT, se o vMix só aceitar uma conexão por vez, o reaproveitamento é justamente o que evita o "sem sinal". |
| Imagem picotando | Aumente **Latency** (250) no vMix e nos Ajustes, e baixe o bitrate para ~1000 kbps. |
| Imagem atrasada demais | Reduza o **Latency** (60 a 120) e use **Keyframe Frequency** de 1 s. Em Wi-Fi ruim não dá para ser instantâneo. |
| Corte não faz nada | Veja se a bolinha está verde. Se estiver amarela, o app está reconectando e **recusa** o toque de propósito, para não cortar atrasado depois. |
| Inputs trocaram de lugar | Ligue "Identificar inputs pelo GUID" nos Ajustes. |

---

## Por dentro (para quem mexer no código)

```
app/src/main/java/br/com/tfeventos/vmixcut/
  core/   cliente da TCP API, leitor do XML, descoberta na rede, tally, medidores   (Kotlin puro, testado)
          + Companion: cliente da Satellite API (SatelliteClient), posição das 32 teclas (CompanionLayout)
          + teste de diagnóstico da API do vMix (VmixApiProbe)
          + OMT: protocolo, receptor (OmtClient), sonda/varredura de portas e escolha PGM/Preview (OmtFinder)
          + OMT áudio: leitura dos quadros FPA1 e conversão para estéreo (OmtAudio), fila e pré-buffer (OmtAudioPlayer)
          + fluxos de vídeo que sobrevivem ao giro da tela (StreamHub + Scheduler)
  data/   ajustes salvos
  net/    redes locais e "usar sempre o Wi-Fi"
  ui/     telas em Jetpack Compose
  video/  fonte de vídeo (SRT ou OMT), trava de segurança do OMT, registro de estatísticas, HandlerScheduler
app/src/video/   versão completa: SRT (ExoPlayer/Media3 + srtdroid), os fluxos SRT (SrtStream/SrtStreams)
                 e a "fachada" que escolhe SRT ou OMT
app/src/lite/    versão sem vídeo
app/src/omtOn/   com OMT: decodificador nativo (cpp/vmx_jni.cpp + libvmx), tela, player, saída de som (AudioTrackSink),
                 os fluxos OMT (OmtStream/OmtStreams) e busca NSD (_omt._tcp)
app/src/omtOff/  sem OMT (peças vazias para o resto compilar igual)
tools/                    (no repositório só o build_native.sh é necessário; os scripts de teste abaixo ficam
                          com a Claudia, na máquina de desenvolvimento, e não precisam ser enviados)
  mock_vmix.py            vMix de mentira (TCP 8099) para testar sem o vMix
  run_core_tests.sh       roda 200+ verificações do núcleo contra o vMix de mentira (e variações: sem saudação,
                          XML grande/lento, tamanho contado errado, enxurrada de eventos, API web de reserva,
                          vMix que derruba a conexão na hora, teste de diagnóstico da API),
                          170+ verificações do OMT contra um remetente OMT de mentira (dados picados, lixo,
                          quedas, quadro lento, varredura de portas, escolha PGM/Preview, áudio: formato,
                          pedir/parar o som, reconexão, fila, falta de dados, troca de taxa)
                          e 130 do cliente e da tela do Companion contra um Companion de mentira (TESTS=sat)
  run_native_test.sh      compila a ponte JNI do decodificador no computador (com um codec de mentira) e testa
                          de verdade o VmxDecoder.kt chamando o C++ (-Xcheck:jni)
  run_player_test.sh      ensaio de ponta a ponta do player OMT: remetente de mentira -> receptor -> player -> ponte
                          JNI -> "tela" que grava (pedidos na ordem certa, tamanhos, trocar resolução, lixo no
                          meio, esconder/mostrar, trava de segurança, PGM e Preview juntos) e o GIRO DA TELA
                          (a tela velha sai, a nova entra, a conexão não cai; segundo plano; fim de vida)
  run_srt_test.sh         o mesmo ensaio do giro para o player SRT, com ExoPlayer, SurfaceView e relógio de mentira
                          (tools/srttest): a tela troca com o vídeo conectado, some por muito tempo (solta a rede),
                          erro e recomeço, som ligado ao girar, endereço com senha nunca vai para o registro
  build_native.sh         compila a libvmx + a ponte JNI para Android arm64 (usado no GitHub Actions)
  check_ui_compile.sh     compila as telas contra "moldes" das bibliotecas (pega import esquecido);
                          FLAVOR=lite|video|full
```

- Os testes do núcleo precisam só de Java e do Gradle instalado: `tools/run_core_tests.sh`.
  O resultado no último ajuste (v2.5) foi **220 verificações do núcleo (inclui o reaproveitamento dos fluxos de vídeo),
  173 do OMT (vídeo e áudio), 139 do Companion (inclui o tamanho da faixa de vídeo em celular e tablet), 27 da ponte JNI,
  104 do player OMT (inclui o giro da tela e os ajustes salvos) e 59 do player SRT (giro, segundo plano, erro), todas
  sem falhas**, incluindo 60 cortes seguidos sem perder nenhum (mediana de ~1 ms no computador local), reconexão
  automática e leitura do XML em pedacinhos.
- O leitor de XML (`MiniXml`) é feito à mão de propósito: roda igual no Android e no PC e aceita as esquisitices
  que o vMix pode trazer. O vMix se apresenta sozinho (`VERSION OK ...`) ao conectar; a busca na rede e o
  cliente entendem essa saudação.
- As telas Compose, o vídeo SRT e o **C++ da libvmx para Android** **só são compilados de verdade no GitHub Actions**;
  a checagem local (`tools/check_ui_compile.sh`) confere o nosso código, não a API real das bibliotecas, e o teste
  da ponte nativa usa um codec de mentira (não decodifica vídeo de verdade).
- O cliente do Companion só foi testado contra um Companion **de mentira** (que segue a documentação da Satellite API);
  o teste com o Companion de verdade é o primeiro uso no evento. O Diagnóstico mostra a conversa (versão, teclas
  recebidas, PING/PONG, erros) para ajustar rápido se algo diferir.
- O OMT recebe **vídeo** (só o codec **VMX1** do vMix) e, só do PGM, **áudio** (float de 32 bits, codec FPA1). Cada quadro
  de vídeo novo substitui o anterior (nada fica na fila), então o atraso fica mínimo; se o decodificador não der conta, o app
  pula quadros em vez de atrasar.
- **Som do OMT:** os quadros vão para uma fila curta (pré-buffer de ~60 ms; se juntar mais de ~300 ms, corta para ~150 ms) e
  de lá para um `AudioTrack` de baixa latência. Se faltar dado, toca silêncio e volta com um fade de 5 ms (sem estalo). Os
  canais são tratados de forma conservadora (1º = esquerdo, 2º = direito; mono vira dois lados iguais). O som do **SRT** é
  o do próprio ExoPlayer (a trilha de áudio liga e desliga sem reiniciar o vídeo). O app não pede foco de áudio (outros
  apps continuam tocando) e o volume é o de mídia do celular. **O áudio do OMT ainda não foi testado com o vMix de verdade**,
  só contra o remetente de mentira que segue o PROTOCOL.md; o Diagnóstico mostra a taxa, os canais e a fila para ajustar.
- **Girar o aparelho (v2.4):** ao girar, o Compose refaz os quadros do Preview e do PGM. Antes, isso desligava e religava
  a conexão de vídeo de cada um (o vMix demora a largar a conexão velha, daí o "sem sinal", e o ExoPlayer/decodificador
  eram criados de novo, travando a tela). Agora cada vídeo é um **fluxo** guardado à parte (`StreamHub`, por endereço): a
  tela que sai "devolve" o fluxo e a que chega "pega" o mesmo, sem reconectar (SRT: o ExoPlayer só troca a SurfaceView;
  OMT: os quadros passam por um repassador para a tela mais nova). O fluxo só é encerrado se ninguém voltar em 2 s; e o
  vídeo só é solto se ficar sem tela visível por 1,5 s (app em segundo plano). Isso também deixa a tela mais leve ao girar
  (nada de criar e destruir decodificador e conexão duas vezes). **O ExoPlayer e a tela de verdade só se confirmam no
  aparelho**: se ainda aparecer "sem sinal" ao girar, mande o Diagnóstico (as linhas "a tela foi refeita, o mesmo fluxo
  continua" mostram que o reaproveitamento funcionou).
- **Nome (v2.5):** o app passou de "TF vMix Cut" para **"TF CuTs"** (ícone, telas, Diagnóstico e nome do painel no Companion).
  O pacote interno (`br.com.tfeventos.vmixcut`), os ajustes salvos, o ID do painel no Companion e a chave de assinatura
  **não mudaram**, por isso a v2.5 instala por cima da v2.4 sem perder nada.
- **Ícone (v2.6):** o ícone ganhou o nome **"TF CuTs"** embaixo do desenho (Preview verde, PGM vermelho e a linha
  do corte), no mesmo estilo do ícone do TF PTZ. Só o ícone mudou: a v2.6 instala por cima da v2.5 sem perder nada.
- Se o app fechar de repente com o OMT ligado, na próxima vez ele volta sozinho para SRT e avisa (trava de segurança).
- Versões: AGP 8.11.1, Kotlin 2.2.20, Gradle 8.14.3, Compose BOM 2025.09.00, Media3 1.8.0, srtdroid 1.9.3
  (as mesmas do app de exemplo do autor da biblioteca, que funciona).

## Fase 2 (ideias)

- **NDI** não está incluído: o SDK do NDI não tem versão livre para Android. O **OMT** (da mesma família de uso,
  gratuito e aberto) faz o papel dele.
- Tally das câmeras, escolher outra saída do vMix para mostrar, controle de volume do PGM dentro do app (hoje é o volume
  de mídia do celular).
- Atalhos extras (replay, títulos, playlist), múltiplas páginas de botões, tally nas câmeras.

## Créditos e licenças

- `SrtDataSource` é baseado no app de exemplo **srtplayer** de Thibault B. (Apache License 2.0).
- **OMT (Open Media Transport)**: o decodificador de vídeo é a **libvmx** (© 2025 Open Media Transport Contributors,
  licença MIT, github.com/openmediatransport/libvmx), compilada para Android durante o build. O protocolo foi
  implementado a partir do PROTOCOL.md e do código de referência **libomtnet** (MIT). Veja `THIRD_PARTY_NOTICES.md`.
- Bibliotecas: **srtdroid** (Thibault B.), **Media3/ExoPlayer** (Google, Apache 2.0), **Jetpack Compose** (Google).
- vMix é marca da StudioCoast. Este app não é afiliado a eles.
