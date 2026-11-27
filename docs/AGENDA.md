# Agenda do Maestro

A Agenda reúne eventos do projeto, de várias contas Google e do Microsoft Outlook/Teams em uma visão mensal. Clique em um dia para ver a programação; clique em um evento para ver descrição, horário, local, link de reunião e participantes, quando existirem. O calendário Microsoft é somente leitura nesta versão.

## Criar um evento

Abra **Agenda → + Evento**. Informe título, início, fim e, se quiser, descrição, local e participantes (um e-mail por linha). Em **Salvar em**, marque uma ou mais opções: **Maestro**, uma agenda da sua conta Google pessoal e/ou uma agenda da conta corporativa. Quando houver uma agenda Google disponível para escrita, nenhuma opção vem marcada: você escolhe explicitamente onde criar. Sem uma agenda Google disponível, Maestro vem marcado. As agendas Google aparecem depois de conectadas e carregadas; somente calendários nos quais você tem permissão de escrita podem ser escolhidos.

Se selecionar duas agendas, o Maestro cria um evento em cada uma. Elas continuam independentes. Se uma criação falhar, o aviso informa qual deu certo e qual falhou; você pode tentar novamente apenas nas agendas que falharam. Os eventos já criados não são desfeitos. Com participantes, o Google poderá enviar convites por e-mail. Eventos locais podem ser editados e excluídos pelo Maestro; para alterar um evento criado no Google, abra-o no Google Agenda.

## Conectar as contas Google

Cada instalação precisa de um cliente OAuth próprio. No [Google Cloud Console](https://console.cloud.google.com/):

1. Crie ou escolha um projeto. Em **APIs e serviços → Biblioteca**, ative **Google Calendar API**.
2. Em **Google Auth Platform → Branding/Audience**, configure a tela de consentimento. Se o app estiver em teste, adicione **as duas contas** como usuários de teste. Uma conta corporativa pode exigir aprovação do administrador.
3. Em **Google Auth Platform → Clients**, crie um cliente **Desktop app/Aplicativo para computador** e copie o **Client ID**. Se as duas contas não puderem usar o mesmo projeto OAuth, crie um cliente para cada uma e informe o ID correspondente ao conectar.
4. No Maestro, abra **Agenda → Google Agenda → Conectar**, cole o Client ID e autorize a primeira conta no navegador. Se o Google devolver o erro `client_secret is missing` depois da autorização, abra esse cliente no Google Cloud, copie o **Segredo do cliente** e preencha o campo opcional no Maestro antes de tentar novamente. Não envie o segredo por chat nem o adicione ao repositório; o Maestro o guarda junto da autorização protegida pelo Windows.
5. Na lateral da Agenda, clique em **+ Conectar outra conta Google**, informe o mesmo Client ID ou o da segunda conta e escolha a outra conta no seletor do Google.
6. Depois de carregar as agendas, abra **+ Evento** e escolha os destinos em **Salvar em**.

O Maestro não recebe sua senha. As novas conexões pedem os escopos `calendar.calendarlist.readonly` para listar calendários e `calendar.events` para ler e criar eventos. Se você já conectou uma conta na versão antiga, ela continua visível em modo leitura; reconecte-a para poder criar eventos. Ao reconectar a mesma conta, a conexão antiga é substituída para que os eventos não apareçam em duplicidade. As autorizações ficam protegidas pelo Windows fora dos arquivos do projeto.

## Conectar Microsoft Outlook / Teams

No [Microsoft Entra admin center](https://entra.microsoft.com/):

1. Abra **Identity → Applications → App registrations → New registration**.
2. Escolha um tipo de conta que inclua a conta Microsoft desejada.
3. Em **Authentication → Add a platform → Mobile and desktop applications**, adicione `http://localhost/maestro-calendar-auth`.
4. Em **API permissions → Add a permission → Microsoft Graph → Delegated permissions**, adicione `Calendars.Read`. A organização pode exigir aprovação do administrador.
5. Copie o **Application (client) ID** e informe-o em **Agenda → Microsoft Outlook / Teams → Conectar**.

Não crie segredo de cliente. O login usa navegador, PKCE e retorno temporário no próprio computador. A Agenda consulta eventos externos quando está aberta ou quando você usa **Atualizar agendas**. Eventos locais funcionam sem internet. Desconectar uma conta Google remove somente aquela conta.

Fontes: [Google Calendar Events: insert](https://developers.google.com/workspace/calendar/api/v3/reference/events/insert), [Google CalendarList: list](https://developers.google.com/workspace/calendar/api/v3/reference/calendarList/list), [Google OAuth para desktop](https://developers.google.com/identity/protocols/oauth2/native-app), [Microsoft Graph: calendários](https://learn.microsoft.com/en-us/graph/api/user-list-calendars?view=graph-rest-1.0).
