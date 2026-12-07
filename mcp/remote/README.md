# MCP remoto v1.6

Endpoint: https://produtividade-mcp.santosghlf.workers.dev/mcp

Ative pelo aplicativo: Mais opções > Agente MCP > Conexão remota. Autorize notificações, ative a sessão e copie o código de pareamento. Adicione o endereço ao cliente MCP que suporta Streamable HTTP e OAuth com PKCE (S256). No ChatGPT, se o recurso de MCP personalizado estiver disponível em sua conta, selecione OAuth/DCR, use a URL e cole o código somente na tela de autorização do servidor. As URLs de retorno aceitas são as oficiais do ChatGPT; não há suporte genérico a todos os clientes OAuth. A sessão dura até uma hora, sem refresh token. Desconecte pelo app ou notificação. Para novo pareamento, abra nova sessão.

A conexão do celular é HTTPS de saída, sem portas abertas no roteador. O Worker encaminha uma operação por vez a um Durable Object efêmero; nenhum banco de tarefas é replicado na nuvem. O conteúdo solicitado transita pelo servidor e pelo cliente IA. As credenciais não são gravadas em logs pelo código. Reinício/evicção do objeto, indisponibilidade de rede ou encerramento do app pelo Android podem terminar a sessão; após timeout de escrita consulte o estado antes de repetir. Não é suporte a sincronização contínua offline.

O servidor anuncia OAuth Protected Resource Metadata, OAuth Authorization Server Metadata, registro público DCR com callback oficial, PKCE S256, código de uso único, bearer vinculado à sessão e acesso por escopo produtividade. A permissão de escrita é aplicada no celular em cada operação. Sem exclusão ou comandos arbitrários. Não publique códigos de pareamento.

Implantação: Worker module worker.mjs, binding Durable Object ROOMS -> RelayRoom, migração SQLite v1 e observabilidade desativada. Testes: node --test mcp/remote/worker.test.mjs. Teste de ponta a ponta com ChatGPT e Android real ainda necessário.
