# Meu Player — como gerar o APK no Windows

App de vídeo, áudio e fotos para Android, sem anúncios e sem internet. Na versão 10 pede a permissão
"Acesso a todos os arquivos" para o gerenciador abrir a memória inteira (uso pessoal, instalação direta).
Feito para o Galaxy Tab A7 (Android 12), mas roda em qualquer Android 8 ou mais novo.

## O que ele faz
- Você adiciona pastas (do tablet, de pendrive ou de cartão SD no adaptador USB) e navega por elas.
- Vídeo: pausar, voltar/avançar 10 s, anterior/próximo, barra de progresso, velocidade (0,25x a 2x, botões − e + no topo),
  toque duplo nas laterais para pular 10 s, deslizar na vertical para volume (direita) e brilho (esquerda),
  deslizar na horizontal para avançar/voltar, preencher tela, girar tela, legendas (.srt/.vtt/.ass com o mesmo nome do vídeo).
- Retoma de onde você parou em cada vídeo.
- Formatos antigos (AVI/DivX, WMV, MKV com AC3/DTS etc.) via decodificador FFmpeg embutido.
- Fotos: JPG, PNG, WebP, GIF, BMP, HEIC; zoom com pinça, toque duplo e passar de foto deslizando.
- Senha para abrir o app (e pede de novo depois de um tempo fora do app), bloqueio de print/gravação de tela
  e prévia escondida na tela de apps recentes.
- Gerenciador de arquivos com acesso à memória inteira (versão 10): na tela inicial, os cartões
  "Gerenciador de arquivos" abrem a raiz do armazenamento interno, do cartão SD e do pendrive (como o
  "Meus Arquivos"). Segure um arquivo ou pasta para selecionar e renomear, mover, copiar, excluir
  (com confirmação), compartilhar, abrir com outro app ou ver detalhes. Também dá para criar pasta,
  pesquisar pelo nome, selecionar vários itens e ordenar. Copiar/Mover pede a pasta de destino.
  Apagar é definitivo (não tem lixeira). Pastas `Android/data` e `Android/obb` continuam bloqueadas pelo Android.
  Na primeira vez, toque em "🔓 Liberar acesso à memória" e ligue "Acesso a todos os arquivos" para o
  "Meu Player NOVO" nos Ajustes do Android.

## Passo a passo
1. Instale o Android Studio: https://developer.android.com/studio (instalação padrão; ele baixa o SDK sozinho).
   Ocupa uns 10 GB no total, o seu PC dá conta com folga.
2. Extraia este zip numa pasta SEM acentos, por exemplo `C:\Projetos\MeuPlayer`.
3. No Android Studio: **Open** → escolha a pasta `MeuPlayer`. Espere o "Gradle sync" terminar
   (na primeira vez baixa bastante coisa, uns 5 a 15 minutos). Se pedir para instalar o SDK 35, aceite.
   Se sugerir atualizar o "Android Gradle Plugin", pode aceitar ou ignorar.
4. Menu **Build → Build Bundle(s) / APK(s) → Build APK(s)**. Ao terminar, clique em **locate**.
   O arquivo é `app\build\outputs\apk\debug\app-debug.apk`.
5. Passe o APK para o tablet (cabo USB, Google Drive, e-mail…), abra no tablet e instale.
   O Android vai pedir para permitir "instalar apps desconhecidos" para o app que você usou para abrir o arquivo.

Atalho: com o tablet no cabo e "Depuração USB" ligada (Opções do desenvolvedor), o botão ▶ Run instala direto.

## Pendrive / cartão de memória
Conecte pelo adaptador USB-C/OTG, toque em **Adicionar pasta** e escolha o pendrive no menu lateral.
A permissão fica guardada; se você tirar o pendrive, a pasta aparece como indisponível até conectar de novo.
No Android 11+ o sistema não deixa escolher a raiz do armazenamento interno nem a pasta Download inteira
pelo "Adicionar pasta"; escolha uma subpasta (ex.: Movies ou uma pasta sua). Para ver a memória inteira
a partir da raiz, use os cartões do **Gerenciador de arquivos** (versão 10).

## Sobre a senha
- Ela protege o ACESSO AO APP. Os arquivos continuam nas pastas originais, e qualquer gerenciador de arquivos os vê.
- Para as imagens do livro, o ideal é guardá-las em uma pasta separada e, se o tablet tiver, usar também a Pasta Segura da Samsung.
- Se esquecer a senha: desinstale e instale o app de novo (isso zera senha e lista de pastas; nenhum arquivo é apagado).

## Se der erro ao compilar
Copie a mensagem de erro e cole no Claude (ou abra esta pasta no Claude Desktop e peça para ler o PROJETO.md).

## Alternativa sem instalar nada: compilar pelo navegador (GitHub)
1. Crie uma conta grátis em github.com e um repositório **privado** novo.
2. Envie o conteúdo desta pasta (botão "uploading an existing file"; arraste tudo, inclusive a pasta oculta `.github`).
3. Aba **Actions** → "Gerar APK" → o build roda sozinho (uns 5 a 10 minutos).
4. Quando ficar verde, abra a execução e baixe `MeuPlayer-apk` na parte "Artifacts". Dentro do zip está o `app-debug.apk`.
Se ficar vermelho, abra o log, copie o erro e mande para o Claude.
