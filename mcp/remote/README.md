# MCP remoto v1.7

Endpoint: https://produtividade-mcp.santosghlf.workers.dev/mcp

Abra Mais opções > Agente MCP > Conexão remota, autorize notificações, inicie a conexão e habilite escrita se desejar. No plugin privado Produtividade, faça a autorização OAuth DCR/PKCE uma vez com o código inicial do celular (válido 10 minutos). OAuth access token dura uma hora e é renovável automaticamente por refresh token rotativo; autorização não tem limite fixo de uma hora. O servidor persiste somente hashes de credenciais e metadados OAuth no Durable Object SQLite. Identidade do telefone armazenada cifrada por chave Android Keystore. Nenhum banco de tarefas é copiado para o servidor.

Pausar desconecta o aparelho sem revogar a autorização; reativar usa a mesma identidade. Revogar invalida access e refresh token no servidor, exige internet e novo consentimento. Não compartilhe códigos. Serviço Android em primeiro plano com notificação, reconexão com atraso progressivo. Pode ser interrompido pelo Android, reinício, falta de internet, suspensão ou limites da Cloudflare. Se offline, ferramentas retornam erro sem perder autorização. Depois de timeout de escrita, consulte estado antes de repetir; não há fila durável de comandos. Reativar o app pode ser necessário após reinício ou force-stop. Nenhum acesso de exclusão.

Testes de protocolo simulam armazenamento persistente, refresh, revogação, isolamento e encaminhamento. Teste com aparelho e plugin real ainda necessário. Atualizar Worker sem nova migração (classe RelayRoom SQLite já existente).
