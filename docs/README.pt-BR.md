# Simeji Clean

[日本語](../README.md) | [English](../README.en.md) | [한국어](README.ko.md) | [简体中文](README.zh-CN.md) | [繁體中文](README.zh-TW.md) | [Русский](README.ru.md) | **Português (Brasil)** | [Bahasa Indonesia](README.id.md) | [Türkçe](README.tr.md) | [Español](README.es.md)

O Simeji Clean é um módulo Xposed que oculta pop-ups promocionais automáticos (como o quiz de conversão) ao abrir o teclado e também oculta o painel de anúncios exibido pelo Simeji na busca da Google Play Store.

Teclas normais, temas, sugestões de conversão e painéis de emoji, figurinhas e kaomoji abertos manualmente continuam funcionando normalmente.

Android 12 ou superior (`minSdk 31`) · Destino Android 16 (`targetSdk 36`) · `arm64-v8a`

## Recursos

- Use o botão **Ocultar promoções** para ativar ou desativar o filtro. O Vector salva a configuração e o Simeji a aplica automaticamente mesmo com o Simeji Clean fechado.
- **Pausar o aprendizado na digitação privada e para outros usuários** — Ativado por padrão e independente do filtro de anúncios. Em campos que solicitam a desativação do aprendizado e em perfis diferentes do usuário 0, como a Pasta Segura e o perfil de trabalho, o Simeji suspende o aprendizado, o registro do histórico e a conversão na nuvem. A conversão local continua disponível.
- O cartão de status usa ícone e mensagem para indicar quando o módulo está pronto, quando um anúncio foi bloqueado, quando o hook não foi confirmado, quando a versão do Simeji não é suportada ou quando a proteção contra falhas está ativa.
- **Recarregar Simeji** reinicia apenas o Simeji. Se o Simeji era o teclado ativo, ele volta a ficar ativo após o reinício; se outro teclado estava selecionado, ele permanece selecionado.
- Todas as telas compartilham um esquema de cores Material 3 que acompanha o modo claro ou escuro do sistema. Em dispositivos compatíveis, ative **Material You** no app para aplicar cores dinâmicas baseadas no papel de parede; quando desativado ou sem suporte, usa o tema azul padrão.
- A tela em tela cheia **Licenças de código aberto** (`LicensesActivity`) reúne o texto completo da MIT License do app e das bibliotecas incluídas e referenciadas, com busca por nome, licença ou ID e cópia de texto e atribuições.

## Idiomas suportados

A interface do app e o README oferecem suporte a **10 idiomas**:

- Japonês, inglês, coreano, chinês simplificado, chinês tradicional, russo, português (Brasil), indonésio, turco e espanhol

O app usa o idioma do sistema por padrão. No Android 13 ou superior, há suporte à configuração de **Idiomas do app** do sistema (`localeConfig`), e você pode abrir os ajustes de idioma diretamente pelo app.

## Requisitos

- Dispositivo Arm de 64 bits (`arm64-v8a`) com Android 12 ou superior (`minSdk 31`; destino Android 16 / `targetSdk 36`).
- Um framework como o Vector com suporte à modern libxposed API 102. A API legada 82 não é suportada.
- Simeji (`com.adamrocker.android.input.simeji`). A análise em dispositivo foi feita na versão 23.7 (`versionCode 968`); as [notas iniciais de teste em dispositivo](testing.md) cobrem a 23.6.1 (`versionCode 966`).

Apenas instalar o APK em um dispositivo padrão sem root não é suficiente. O acesso root (`su`) solicitado na inicialização serve apenas para o botão de recarregar; configurações e hooks continuam funcionando caso você recuse.

## Instalação

1. Instale o APK assinado pelo [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) ou pelo [GitHub Releases](https://github.com/OneUI-Mods/simeji-clean/releases) e **abra o Simeji Clean uma vez**.
2. Ative o Simeji Clean no Vector e selecione **apenas o Simeji** no escopo. Não é necessário adicionar Play Store, SystemUI, Sistema Android nem outros apps de entrada.
3. Recarregue o Simeji e abra a pesquisa da Play Store. Não é preciso reiniciar o dispositivo nem fazer reinicialização suave.
4. Confira o cartão de status no Simeji Clean e verifique se o painel branco de anúncios não aparece mais acima do teclado.

Após a instalação ou atualização, abra o Simeji Clean para consultar o estado atual do módulo em execução no Simeji. Não é preciso abrir o teclado para fazer essa verificação.

## Migração a partir da v0.2.0

A partir da v0.2.1, o ID do aplicativo voltou a ser `net.ryuya_dev.simejiclean`, o mesmo da série v0.1.x. A nova versão é instalada separadamente da v0.2.0, exigindo nova configuração:

1. Desative a v0.2.0 (`dev.ryuya.simejiclean`) no Vector.
2. Instale e abra o novo APK, depois ative a nova versão no Vector mantendo apenas o Simeji no escopo.
3. Recarregue o Simeji e, após confirmar o funcionamento, desinstale a versão antiga.

## Desativação e recuperação

Desative os dois interruptores para interromper as duas funções. Você também pode desativar o módulo no Vector e recarregar o Simeji. O módulo não altera partições do sistema, o APK do Simeji nem configurações de anúncios existentes.

A proteção contra falhas (`StartupGuard`) verifica o processo anterior, o intervalo, o motivo de encerramento e a importância para identificar travamentos Java ou nativos durante a inicialização ou execução dos hooks. Três travamentos consecutivos em curto intervalo pausam os hooks na próxima inicialização. Paradas forçadas comuns e falhas tratadas de descoberta em versões não suportadas não contam. Essa proteção não garante prevenção contra todos os loops de inicialização do sistema.

Atualizar o Simeji Clean ou o Simeji redefine automaticamente a proteção contra falhas. Para retomar manualmente, toque em **Redefinir proteção contra falhas** no app e recarregue o Simeji.

## Compatibilidade, limitações e privacidade

- **Análise dinâmica** — `PopupDiscovery` usa dexlib2 (`org.smali:dexlib2:2.5.2`) para identificar os alvos de hook no APK do Simeji por referências de layout, tipos, padrões de código e relações de chamada. Reutiliza cache para o mesmo APK e reanalisa após atualizações.
- **Compatibilidade** — A proteção começa após o carregamento das configurações e a instalação dos hooks. Se uma atualização do Simeji alterar um alvo opcional, como o histórico de símbolos ou a conversão na nuvem, essa função poderá continuar operando normalmente.
- **Inicialização** — o armazenamento criptografado do dispositivo (DE) mantém configurações e status do `ConfigStorage`, cache do `PopupDiscovery` e estado do `StartupGuard` disponíveis antes do primeiro desbloqueio após reiniciar (Direct Boot).
- **Escopo de processo** — os hooks executam apenas no processo principal de teclado (IME) do Simeji, desconectando-se imediatamente de processos auxiliares e pacotes não relacionados.
- **Privacidade** — O módulo identifica a Play Store pelo pacote e a entrada privada pelos sinalizadores do IME e pelo usuário. Não registra textos ou sugestões. Ignora pedidos de conversão na nuvem compatíveis, sem filtrar todo o tráfego nem solicitar permissão de rede.

## Desenvolvimento e licença

**0.2.19** (`versionCode 27`) — Corrigido um problema que deixava o hook sem confirmação até a abertura do teclado.

O APK de lançamento tem como alvo apenas a ABI `arm64-v8a` e usa R8 para reduzir código e recursos. O build utiliza `localeFilters` para manter apenas os 10 idiomas suportados (`en`, `ja`, `ko`, `b+zh+Hans`, `b+zh+Hant`, `ru`, `pt-rBR`, `in`, `tr`, `es`) e exclui metadados desnecessários, reduzindo o tamanho do APK e o uso de memória DEX no processo do Simeji.

O Simeji Clean é distribuído sob a [MIT License](../LICENSE). Chaves de assinatura e APKs de terceiros não estão incluídos no repositório.

[Desenvolvimento e análise](development.md) · [Ambiente de compilação](build-environment.md) · [Empacotamento de lançamento assinado](releasing.md)

## Apoie o desenvolvimento

Se este projeto é útil para você, considere apoiar meu trabalho pelo [GitHub Sponsors](https://github.com/sponsors/ryuya0124).

[![Apoie o desenvolvimento](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
