# JoojKeys

Teclado Android simples, feito em Kotlin (sem Compose no teclado, para ficar leve em aparelhos de 4 GB).

## O que tem
- Visual inspirado no teclado da Samsung (preto AMOLED no escuro, ícones em círculos, paisagem centralizada com linha de números; claro/escuro automático, altura ajustável)
- **Balão ao tocar na letra** estilo iPhone e **variações ao segurar** (á à ã â…, ç, etc.): deslize e solte para escolher
- **Corretor offline** pt-BR e inglês: autocorreção no espaço, desfaz ao apagar logo em seguida, restaura acentos ("voce" → "você"), aprende as palavras que você digita (só no aparelho), sugestões e próxima palavra
- Maiúscula automática, dois espaços viram ponto, deslizar na barra de espaço move o cursor, linha de números opcional
- **Ferramentas** (botão de quatro quadradinhos à esquerda da barra de sugestões):
  - Deslizar para digitar (swipe) offline
  - Emojis (Unicode 17, tons de pele ao segurar, recentes)
  - Área de transferência com filtros, imagens, itens fixados e capturas de tela recentes
  - Altura do teclado e ajustes rápidos sem sair da conversa
  - Tradução offline (ML Kit) do texto do campo ou do trecho selecionado
  - Modo de edição de texto (setas, selecionar, palavra a palavra, início/fim, copiar/colar, desfazer/refazer)
  - Atalho para os ajustes

- **Temas**: cores prontas, cor de destaque e foto de fundo (com ajuste de posição, véu e opacidade das teclas)

## Como gerar o APK sem PC
1. Crie um repositório vazio no GitHub e suba todos os arquivos desta pasta.
2. Abra a aba **Actions** → "Build APK" (roda sozinho a cada push).
3. Quando terminar, abra a execução e baixe o artefato **JoojKeys-debug-apk**.
4. Instale o `.apk`, abra o app JoojKeys e siga os passos 1 e 2 na tela.

## Estrutura
- `JoojKeysService.kt` – serviço do teclado (digitação, corretor, painéis)
- `KeyboardView.kt` – desenho das teclas, toque, balão e popups
- `Layouts.kt` – layouts (letras, símbolos) e variações
- `Predictor.kt` – dicionário, correção, aprendizado
- `TopBar.kt`, `Panels.kt`, `ClipboardStore.kt` – barra, painéis e histórico
- `SettingsActivity.kt`, `Prefs.kt`, `Ui.kt`, `Icons.kt`

## Privacidade
- Nada do que você digita sai do aparelho. A permissão de fotos é opcional e só serve para mostrar as capturas de tela no teclado. A de internet existe só para o ML Kit baixar cada idioma de tradução uma vez (≈30 MB).
- Campos de senha, e-mail e URL não têm sugestões nem aprendizado; modo anônimo dos apps é respeitado.

## Créditos
Dicionários gerados com [wordfreq](https://github.com/rspeer/wordfreq) (dados CC BY-SA 4.0).
