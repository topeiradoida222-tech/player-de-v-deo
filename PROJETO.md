# PROJETO — Meu Player (passagem de bastão)

Quem for continuar este projeto (Claude Desktop, DeepSeek ou outro): leia isto antes de mexer.

## Objetivo
Player de vídeo/áudio/fotos para o Galaxy Tab A7 (Android 12) do dono, sem anúncios, com senha, leitura de pendrive/SD
e retomar de onde parou. Uso pessoal. O dono prefere receber o resultado completo, sem propostas "em etapas".

## Estado
- v10 compilada localmente (Gradle, JDK 17, SDK 35) e no GitHub Actions; em teste no tablet do dono.
- Build: Android Studio no Windows, `Build > Build APK(s)`, ou `./gradlew assembleDebug`. Gradle 8.10.2, AGP 8.7.3,
  Kotlin 2.1.21, compileSdk 35, minSdk 26, targetSdk 34.

## Arquitetura (pasta app/src/main/java/com/meuplayer/app)
- App.kt: callbacks de ciclo de vida de todas as telas. Aplica FLAG_SECURE e controla o bloqueio por senha
  (trava depois de `Prefs.graceMs` em segundo plano; esconde a tela com INVISIBLE enquanto a LockActivity abre).
- LockActivity.kt: tela de senha (modo entrar e modo `mode=set` para definir/alterar). Senha guardada como PBKDF2 + sal em Prefs.
- MainActivity.kt: lista de pastas (SAF, permissão persistente), "Abrir um arquivo", ajustes.
- BrowserActivity.kt: navega pasta a pasta (grade com miniaturas via Glide), monta a playlist em `Session`.
- PlayerActivity.kt: Media3/ExoPlayer + `NextRenderersFactory` (FFmpeg) + PlayerView padrão; barra de topo própria
  (voltar, título, velocidade, girar, preencher), gestos, legendas externas, retomar posição, pausa ao sair do app.
- ImageViewerActivity.kt + ZoomImageView.kt: fotos com zoom e ViewPager2.
- Storage.kt: listagem via DocumentsContract, classificação por extensão/MIME, `Session` (lista em memória entre telas).
- Prefs.kt: SharedPreferences (pastas, senha, posições de retomada, ajustes). Ui.kt: helpers de interface (toda a UI é criada em código, sem XML de layout).

## Decisões
- v10: gerenciador de arquivos usa `MANAGE_EXTERNAL_STORAGE` ("Acesso a todos os arquivos") + `java.io.File` para
  abrir a raiz da memória interna, cartão SD e pendrive (o seletor SAF do Android 12 bloqueia escolher a raiz).
  As pastas antigas do player (SAF) continuam funcionando do jeito que estavam.
- Dependências: media3 1.7.1 (a versão da NextLib `io.github.anilbeesetti:nextlib-media3ext:1.7.1-0.9.0` precisa casar com a do Media3).
  A NextLib é GPL v3: ok para uso pessoal; se distribuir o app, distribua o código também.
- Se a classe `NextRenderersFactory` não for encontrada, confira o pacote no README da NextLib (hoje: `io.github.anilbeesetti.nextlib.media3ext.ffdecoder`).

## Ideias para depois
- Biometria/digital além da senha; criptografar as fotos de verdade (hoje a senha só protege o acesso ao app).
- Picture-in-picture, fila de reprodução, ordenar por data, modo "só fotos" em tela cheia com apresentação de slides.

## Privacidade (v2)
- Miniaturas: Glide com `DiskCacheStrategy.NONE` (nada de miniatura em disco); cache de memória é limpo quando o app vai para segundo plano; `App.onCreate` apaga o cache de disco antigo.
- Discos externos (volume diferente de `primary`/`home` no provedor externalstorage): NÃO guardam permissão persistente, nome nem posição de retomada.
  Ficam em `TempSources` (memória), e são esquecidos após 2 min fora do app ou ao fechar o app. Pastas do armazenamento interno continuam salvas.
- Ordenação na BrowserActivity (nome, data, tamanho); a escolha fica em `Prefs.sortMode`.
- Assinatura fixa: `app/meu.keystore` (senha `meuplayer`), para atualizar sem desinstalar. Uso pessoal; não publicar na loja com essa chave.

## Ajustes v3
- Player gira junto com o tablet (`SCREEN_ORIENTATION_FULL_SENSOR`); o botão ⟳ alterna entre "gira junto" e "travado deitado".
- Barra de cima em duas linhas, ícones grandes. Volume: arrastar muda o volume do PRÓPRIO player (`player.volume`, passos de 1%, zona morta de 60 px); botões 🔉🔊 mudam 5%. As teclas físicas continuam mudando o volume do sistema.
- Ordenar por tipo (vídeo, áudio, foto, depois extensão).

## Ajustes v4
- Desempenho: `Entry` guarda `sortKey`/`ext` pré-calculados; ordenação feita no executor (não na thread principal); a pasta só é recarregada uma vez (onResume só atualiza a lista). Legendas externas: filtra só os arquivos de legenda (antes era quadrático e rodava na thread principal).
- Aleatório: botão 🔀 na pasta (vídeos/áudios ou fotos da pasta atual, sem subpastas); no player o botão de embaralhar do controle e modo repetir tudo; nas fotos, 🔀 e ▶ (apresentação a cada 5 s).

## Ajustes v10 (gerenciador de arquivos com acesso à memória inteira)
- `AllFiles.kt`: `hasAccess` (Environment.isExternalStorageManager no Android 11+; READ+WRITE no 10 ou anterior),
  `openSettings` (ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION), `volumes` (StorageManager.storageVolumes:
  interno, cartão SD, pendrive), `primaryRoot`, `volumeOf`, `isInside`, `freeSpaceText`, `mimeOf`, `entryOf`,
  `FileItem` (arquivo/pasta com nome, tamanho, data, tipo).
- `FileManagerActivity.kt`: tela inicial do gerenciador = lista de locais (interno/SD/pendrive com espaço livre);
  dentro de uma pasta = grade com miniaturas, caminho, ordenar, "Locais", "Nova pasta", "Pesquisar" (nome),
  "Selecionar", e na seleção: Renomear, Mover, Copiar, Excluir (confirmação, definitivo), Compartilhar,
  Abrir com, Detalhes. Vídeos/áudios abrem no `PlayerActivity` e fotos no `ImageViewerActivity` usando
  `Entry.uri = file://…` via `Session` (legendas externas continuam vindo de `Session.siblings`).
  Copiar/mover: `java.io.File` em blocos de 256 KB com cancelamento; copiar tem rollback do parcial; mover tenta
  `renameTo` e, se cair em outro volume, copia e só então apaga o original; nome repetido vira "nome (1).ext";
  não deixa pasta ir para dentro dela mesma.
- `PathPickerActivity.kt`: escolhe a pasta de destino (locais + subpastas) e devolve `path`.
- `MainActivity.kt`: tela inicial ganhou a seção "📂 Gerenciador de arquivos" com cartão para liberar o acesso
  (abre Ajustes; ao voltar com a permissão ligada, abre o gerenciador na memória interna) e um cartão por volume.
  As pastas SAF antigas continuam logo abaixo ("Meu Player · pastas de vídeos e fotos").
- `AndroidManifest.xml`: `MANAGE_EXTERNAL_STORAGE` (tools:ignore ScopedStorage), READ/WRITE com maxSdkVersion 29,
  `requestLegacyExternalStorage=true`, `FileManagerActivity`, `PathPickerActivity` e `FileProvider`
  (`${applicationId}.fileprovider`, `res/xml/file_paths.xml` com root-path/external-path) para Compartilhar/Abrir com.
- `Storage.isExternal` entende `file://`: só `/storage/emulated/0`, `/storage/self/primary` e `/sdcard` contam como
  internos; cartão SD e pendrive continuam sem guardar posição de retomada.
- Limitações: `Android/data` e `Android/obb` continuam bloqueados pelo Android; a permissão `MANAGE_EXTERNAL_STORAGE`
  é permitida para instalação direta (side-load), mas a Play Store restringe apps com ela. Uso pessoal.
- Título do vídeo agora começa com "v10 · "; faixa verde "✔ VERSÃO 10 NOVA"; APK `MeuPlayer-v10-INSTALE-ESTE.apk`.

## Ajustes v9 (gerenciador de arquivos dentro do navegador de pastas)
- `BrowserActivity` virou também um gerenciador de arquivos básico, sem mexer no player (v8 continua igual):
  segure um item (ou toque em "☑ Selecionar") para entrar no modo de seleção; a barra de seleção tem
  Renomear, Mover, Copiar, Excluir (com confirmação; pasta apaga tudo dentro), Compartilhar, Abrir com e Detalhes.
- Botões novos na barra: "＋ Nova pasta" e "🔍 Pesquisar" (filtra pelo nome dentro da pasta atual).
- Arquivos que não são vídeo/áudio/foto (pdf, zip, txt, legenda…) aparecem na grade com tamanho e extensão;
  tocar neles abre o "Abrir com" do Android. Dá para voltar ao estilo antigo em Ajustes → "mostrar todos os arquivos".
- Pasta de destino de Copiar/Mover: nova `FolderPickerActivity` (lista locais, navega em subpastas, confirma).
  Copiar usa `Storage.copyEntry` (cria o documento e passa o conteúdo em blocos; pastas copiam com subpastas;
  se falhar/cancelar, apaga o parcial). Mover tenta `DocumentsContract.moveDocument` (mesma memória) e, se não der,
  copia tudo e só então apaga o original. Nome repetido no destino vira "nome (1).ext". Barra de progresso com Cancelar.
- Permissão de escrita: ao adicionar pasta, `MainActivity` agora guarda READ+WRITE (`Storage.persistTree`).
  Pastas antigas que só tinham leitura mostram uma faixa "🔒 Esta pasta está só para leitura" no navegador;
  tocar nela (ou tentar alterar) abre o seletor do Android uma vez para liberar. Discos externos continuam sem
  permissão persistente (só valem na sessão, via `TempSources`).
- `Storage.kt`: `canWrite`, `persistTree`, `releaseTree`, `replaceSource`, `uniqueName`, `freeNameIn`, `createFolder`,
  `rename`, `delete`, `copyEntry`, `moveEntry`, `listChildren(..., includeHidden)`.
- `Prefs`: `showAllFiles` (padrão true) e `setSources`. `Android/data` e `Android/obb` continuam bloqueados pelo Android.

## Ajustes v8 (posição do painel calculada na mão)
- Fotos da v7 no tablet provaram que a v7 estava instalada, mas o painel aparecia errado:
  título e ajustes no topo, botões do vídeo no meio da tela e a linha do tempo sumida.
- Na v8 a raiz do player virou uma ViewGroup própria (`PlayerRoot`) que calcula as coordenadas:
  o vídeo ocupa a tela toda; o painel é medido com altura fixa (título 34dp + ajustes 60dp +
  botões 76dp + linha do tempo 68dp + margens) e desenhado SEMPRE em `y = alturaTela - alturaPainel`.
- Não usamos mais gravity/weight/wrap_content na vertical. Cada faixa tem altura exata em dp.
- Os botões dentro de cada faixa continuam com peso horizontal (funcionava no tablet).
- Título do vídeo agora começa com "v8 · "; faixa verde "✔ VERSÃO 8 NOVA"; APK `MeuPlayer-v8-INSTALE-ESTE.apk`.

## Ajustes v7 (para descobrir qual app está instalado no tablet)
- Nome do app mudou para "Meu Player NOVO" (aparece embaixo do ícone e em Configurações > Apps).
- Tela inicial mostra "✔ VERSÃO 7 NOVA · controles do vídeo embaixo" em verde e fonte grande.
- Título do vídeo no player começa com "v7 · ".
- O APK gerado pelo GitHub agora se chama `MeuPlayer-v7-INSTALE-ESTE.apk` (antes era `app-debug.apk`,
  que podia se confundir com um APK velho de mesmo nome já guardado no tablet).

## Ajustes v6
- Player: linha do tempo virou a última linha do painel (bem embaixo), com o botão ← de voltar à tela anterior no canto inferior esquerdo.
- Os botões do vídeo (⏮ ⏪ ⏸ ⏩ ⏭) ficaram centralizados, logo acima da linha do tempo.
- Versão 6.0 (versionCode 6) para dar para conferir na tela inicial se o tablet está com o app novo.

## Ajustes v5 (interface do player embaixo)
- `PlayerView.useController = false`: os controles agora são nossos, em um painel único na parte de baixo (PlayerActivity.buildUi):
  título, linha do tempo (SeekBar), linha de ajustes (velocidade, volume, embaralhar, repetir, legenda CC, faixa de áudio, girar, preencher) e, na linha mais de baixo, ← voltar à esquerda + anterior, −10 s, play/pause, +10 s, próximo.
- Toque simples na tela mostra/esconde o painel (some sozinho após 4 s tocando). Gestos de brilho/volume/avançar continuam.
- Legenda e áudio: diálogo com `TrackSelectionOverride` (showTracks).
