# Guia de release

Como publicar um APK assinado do YutaDL na aba **Releases** do GitHub, para as pessoas instalarem sem compilar.

Há dois caminhos. O **automático** é o recomendado: você só envia uma tag e o GitHub compila, assina e publica.

> **Regras de ouro**
> - **Nunca** envie o `.jks` nem o `keystore.properties` para o repositório (o `.gitignore` já bloqueia).
> - **Guarde um backup da key** fora do PC (pen drive, nuvem privada). Se perder a key, não dá mais para atualizar o app para quem já instalou: o Android exige a mesma assinatura.
> - A cada versão nova, **aumente o `versionCode`** (1, 2, 3...) e ajuste o `versionName` em `app/build.gradle.kts`. Sem isso o Android não aceita a atualização por cima.

---

## Caminho A: automático (GitHub Actions)

O workflow é o `.github/workflows/release.yml`. Faça a configuração uma vez só.

### 1. Converter a key em texto (PowerShell)

Isto copia a key em Base64 para a área de transferência (troque o caminho se a sua key estiver em outro lugar):

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\Downloads\yutadl-release.jks")) | Set-Clipboard
```

### 2. Criar os 4 secrets no GitHub

No repositório: **Settings > Secrets and variables > Actions > New repository secret**. Crie estes quatro:

| Nome | Valor |
|---|---|
| `KEYSTORE_BASE64` | cole o que foi copiado no passo 1 |
| `KEYSTORE_PASSWORD` | senha da keystore |
| `KEY_ALIAS` | o alias da key (no seu caso, `yutadl`) |
| `KEY_PASSWORD` | senha da key |

Os secrets ficam criptografados e não aparecem nos logs nem para quem clonar o repositório.

### 3. Preparar a versão

Em `app/build.gradle.kts`, ajuste `versionCode` e `versionName`. Na primeira versão já está `1` e `"1.0"`.

```powershell
cd ~\Downloads\YutaDL
git add .
git commit -m "Versão 1.0"
git push
```

### 4. Criar a tag e enviar

O nome da tag vira o nome do APK. Para a versão `1.0`:

```powershell
git tag v1.0
git push origin v1.0
```

### 5. Acompanhar

Abra a aba **Actions** do repositório e espere o workflow **Release APK** ficar verde (alguns minutos). Depois, em **Releases**, aparece a versão `v1.0` com:

- `YutaDL-v1.0.apk`
- `YutaDL-v1.0.apk.sha256` (para quem quiser conferir a integridade do arquivo)

Se o workflow ficar vermelho com a mensagem "Faltam secrets", algum dos 4 secrets está sem valor ou com o nome errado.

### Próximas versões

Aumente `versionCode`/`versionName`, faça commit e push, e crie uma tag nova (`v1.1`, `v1.2`...). Não reutilize uma tag antiga.

---

## Caminho B: manual (Android Studio)

Use se não quiser guardar a key no GitHub.

1. Garanta que o `keystore.properties` está na raiz do projeto com os dados da key.
2. No Android Studio: **Build > Select Build Variant** e deixe `app` em **release**.
3. **Build > Build Bundle(s) / APK(s) > Build APK(s)**. O APK sai em `app\build\outputs\apk\release\`.
4. No GitHub: **Releases > Draft a new release**.
5. Em **Choose a tag**, digite `v1.0` e escolha **Create new tag**.
6. Dê um título (ex.: `YutaDL 1.0`), descreva as novidades e arraste o APK para a área **Attach binaries**.
7. Clique em **Publish release**.

---

## Conferir se o APK está assinado

Com o `apksigner` do Android SDK (pasta `build-tools`):

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\<versão>\apksigner.bat" verify --print-certs .\YutaDL-v1.0.apk
```

Troque `<versão>` pela pasta que existir no seu SDK. Se o APK estiver assinado, ele mostra o certificado. Para ver o hash do arquivo:

```powershell
Get-FileHash .\YutaDL-v1.0.apk -Algorithm SHA256
```

## Problemas comuns

- **O celular diz "app não instalado":** já existe uma versão com outra assinatura (por exemplo, um APK debug). Desinstale a antiga e instale a nova.
- **"Atualização não instalada":** o `versionCode` não aumentou.
- **O APK sai como `app-release-unsigned.apk`:** o `keystore.properties` não foi lido. Confira se ele está na raiz do projeto e se o caminho do `storeFile` usa `/`.
