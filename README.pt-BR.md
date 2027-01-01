# YutaDL

[English](README.md) · **Português**

App Android para baixar vídeos, áudios e fotos de **Instagram, TikTok, YouTube, Facebook** e muitos outros sites. Sem login, sem cadastro e gratuito.

<p align="center">
  <img src="docs/screenshots/home.png" width="240" alt="Início">
  <img src="docs/screenshots/download.png" width="240" alt="Download concluído">
  <img src="docs/screenshots/format.png" width="240" alt="Escolha do formato">
  <br>
  <img src="docs/screenshots/history.png" width="240" alt="Histórico">
  <img src="docs/screenshots/menu.png" width="240" alt="Ações de um item">
  <img src="docs/screenshots/settings.png" width="240" alt="Ajustes">
</p>

<sub>As capturas mostram a interface em português e em inglês. O app também está em espanhol e segue o idioma do celular.</sub>

> **Aviso:** o YutaDL serve para baixar conteúdo que você tem direito de baixar. O uso fica por conta do usuário. Respeite os direitos autorais e os termos de uso de cada plataforma.

## Instalar (sem compilar)

1. Abra a página de [**Releases**](../../releases/latest) e baixe o `YutaDL-vX.Y.apk` mais recente (serve em qualquer aparelho compatível). Há também versões menores: `_arm64` para celulares de 64 bits e `_armv7` para 32 bits.
2. Abra o arquivo no celular. Se o Android pedir, permita a instalação de apps pelo navegador ou gerenciador de arquivos.
3. Pronto. É preciso Android 10 ou superior. Depois disso, as novas versões podem ser instaladas de dentro do app.

## Como usar

1. Copie o link e abra o YutaDL: links de Instagram, TikTok, YouTube e Facebook entram sozinhos. Também dá para tocar em **Compartilhar** no outro app, ou colar qualquer outro link na mão.
2. A prévia do vídeo aparece sozinha.
3. Toque em **Baixar**.

Os arquivos são salvos na pasta **Download** do celular.

## Recursos

- Download por compartilhamento ou colando o link, com colar automático para Instagram, TikTok, YouTube e Facebook
- Progresso e tempo restante, também numa notificação com botão **Cancelar**
- Formato só para um vídeo, ou salvo como padrão
- Histórico com busca, tamanho, data e duração, e ações para compartilhar, abrir a pasta, baixar de novo ou apagar
- Vídeos e áudios abrem no player do celular
- Cores dinâmicas do Material You no Android 12+, com azul suave nas versões anteriores
- Formatos: **MP4 (melhor qualidade)**, **MP4 até 720p** (arquivo menor) e **só áudio (MP3)**
- Histórico dos downloads com seleção múltipla e apagar, em interface de vidro
- **Atualização dentro do app:** o YutaDL consulta as Releases do GitHub e se atualiza sozinho (**Ajustes > Procurar atualização do app**)
- O motor de download (yt-dlp) se atualiza sozinho a cada 24 h. Se algum site parar de funcionar, dá para atualizar na mão em **Ajustes**
- Tutorial rápido no primeiro uso
- Interface com efeito de vidro, em português, inglês e espanhol

## Requisitos

- Android 10 ou superior (minSdk 29)
- Arquiteturas: arm64-v8a e armeabi-v7a

## Tecnologias

- Kotlin e Views do Android
- [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) (yt-dlp + FFmpeg)
- [tikwm](https://www.tikwm.com) para links do TikTok

## Compilar o código

Pelo Android Studio (JDK 17) ou pelo terminal:

```bash
./gradlew assembleDebug
```

O APK sai em `app/build/outputs/apk/debug/`. Cada push também gera um APK debug no GitHub Actions (**Actions > Artifacts**).

### Build release assinado

1. Copie `keystore.properties.example` para `keystore.properties` e preencha com os dados da sua key.
2. Rode `./gradlew assembleRelease`.

Sem o `keystore.properties` o projeto compila normalmente, só que o APK release sai sem assinatura. Para quem mantém o projeto: veja o [guia de release](docs/RELEASING.md).

## Licença

[GNU General Public License v3.0](LICENSE). Você pode usar, estudar, modificar e compartilhar este app, desde que as obras derivadas sejam distribuídas sob a mesma licença.

## Contato

- Telegram: [@RX580xsk](https://t.me/RX580xsk)
- GitHub: [RX580xsk](https://github.com/RX580xsk)
