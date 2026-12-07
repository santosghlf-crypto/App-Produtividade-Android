# Revisão 1.1 — 27/11/2026

## Defeitos encontrados e tratados
- Mapa: a View anterior ficava dentro de ScrollView + HorizontalScrollView, sujeita a cortes e disputa de gestos. Novo viewport com desenho em coordenadas próprias, zoom, pan, enquadramento, retorno à raiz e lista acessível. Layout iterativo, sem estouro de pilha em árvores profundas.
- Timer: callbacks de segundo em segundo fora da tela e com app em segundo plano. Cancelamento no onPause, timer ativo apenas na tela Foco quando há sessão.
- Agenda: tarefas sem lembrete ficavam fora do calendário. Inclui prazos e adiamentos; lembrete novo considera o dia selecionado.
- Recorrência mensal: o dia da ocorrência poderia derivar (31 → 28 → 28). Nova coluna repeatAnchor, com migração SQLite não destrutiva v1 → v2; backups antigos continuam legíveis.
- Recorrência: adiar pelo cartão não deve sobrescrever a próxima ocorrência de uma série.
- Notificações: ações de notificações antigas têm identidade própria pelo instante do aviso.
- Backup: detecção de ciclos e pais ausentes passa a ser linear.
- Navegação: novo cabeçalho, ícones, estados selecionados, feedback de toque e transições curtas que respeitam a configuração de animação do Android.
- Criação de árvore explícita, caminho do ramo, exclusão de árvore extra com confirmação.

## Validação
GitHub Actions: testes unitários de layout, vínculos, recorrência; assembleDebug; lintDebug. Não equivale a teste em dispositivo real.

## Limites ainda existentes
- Alarmes são notificações sonoras, não despertador contínuo. Dependem de permissões, modo Não Perturbe, regras de bateria e condições do sistema.
- Interface ainda usa Views nativas e listas de cartões; dados e backups grandes podem causar trabalho na thread principal. Próxima etapa: paginação de todas as telas e I/O em executor.
- APK é de desenvolvimento. A chave de assinatura da v1.0 não foi preservada pelo runner; exportar backup antes de desinstalar se o Android rejeitar a atualização. Cache da chave de debug da v1.1 é melhor esforço, não assinatura de produção.
- Sem sincronização em nuvem. Não foram realizados testes físicos de toque, zoom, alarme e migração.

## Revisão 1.2 — interface e mapa
- Cabeçalho único, seletor de árvore compacto, menu contextual, cartões de ramos compactos e ações principais em grafite.
- Mapa com cápsulas de largura variável (76–154 unidades), linhas curvas, grade discreta e ferramentas flutuantes.
- Modo Mover: arrastar um nó desloca seus descendentes, sem mudar os vínculos. Toques normais abrem os itens. Pinça ou gesto cancelado desfaz o arraste ainda não salvo.
- Posições relativas persistidas na coluna mapX/mapY; gravação somente ao soltar. Migração SQLite v1/v2 → v3 sem apagar itens; exportação e importação com posições e compatibilidade com backups antigos. O layout automático de base pode mudar quando novos nós são adicionados; os deslocamentos personalizados são mantidos.
- Auto-organizar limpa apenas as posições da árvore selecionada, com confirmação. Zoom e enquadramento animados respeitam a configuração de animações do sistema.
- Testes de deslocamento de descendentes, isolamento dos irmãos, reset e validação de coordenadas. Teste em aparelho real continua necessário.

## Revisão 1.3
- Aparência clara, escura ou do sistema, persistida. Paleta própria para mapa, painéis e componentes; estilos nativos separados para calendário, seletores de data/hora e confirmações.
- Painéis de ação e formulários principais em bottom sheets nativas, campos preenchidos e ações agrupadas.
- Arraste com eventos de toque diretos, limite de movimento, suporte a toque prolongado e cancelamento por pinça. Ferramentas fora da área do mapa. O modo de edição permite arrastar imediatamente. A alteração do ramo pai rejeita ciclos e mantém tarefas.
- Foco: opções rápidas e duração personalizada de 1–240 minutos, persistida. Alteração antes de iniciar a sessão; para mudar durante uma sessão é preciso encerrá-la.
- Dois novos testes de transformação de coordenadas e limites. Não substituem validação de gestos, teclado e tema em dispositivo real.

## Revisão 1.4
- Criação explícita de ramos e sub-ramos em qualquer nível, com caminho do pai no formulário e foco no nó criado.
- Recolher/expandir descendentes sem apagar dados, mantendo posições do layout completo; indicador de profundidade e quantidade visível.
- O botão + permite escolher o ramo pai. Tarefas permanecem folhas; ramos/áreas/projetos podem conter outros ramos e tarefas.
- Estado de recolhimento temporário na sessão, sem mudança no banco. Três testes novos para hierarquias profundas, recolhimento e deslocamentos herdados. Validação de interação em aparelho ainda necessária.

## Revisão 1.5 — agente MCP local
- Sessão desligada por padrão, bind somente em 127.0.0.1, chave aleatória de 256 bits por sessão, comparação em tempo constante, limite de tamanho e timeout. Encerramento ao sair do app.
- Leitura por padrão; escrita por opção explícita. Operações restritas, sem comandos arbitrários, sem exclusão. Escritas usam a lógica de alarmes e a mesma thread principal das edições da interface. Ponte MCP via stdio no computador e ADB USB; sem hospedagem remota.
- Testes de rejeição de ciclos e da ponte Python. Necessita teste integrado real e revisão de segurança antes de qualquer exposição remota.

## Revisão 1.6
- Worker HTTPS e Durable Object de sessão efêmera. OAuth público DCR/PKCE S256 com callback ChatGPT, códigos de uso único, credenciais aleatórias e expiração. Dados de tarefas não persistidos no servidor.
- Serviço Android foreground dataSync iniciado pelo usuário, notificação de desconexão e limite de uma hora. Escrita revogável no celular, sem exclusão. Sem refresh token; em falhas consultar estado antes de repetir.
- Teste integrado com cliente real e dispositivo físico permanece necessário; não considerar auditoria de segurança independente.

## Revisão 1.7
- Hashes de credenciais OAuth persistidos em SQLite do Durable Object; refresh rotativo, access token de 1h, autorização sem prazo fixo. Pausa distinta de revogação. Identidade cifrada no Android Keystore. Reconexão progressiva, sem repetição automática de escrita. Teste de persistência após reconstrução do objeto, renovação e revogação com mock; validação real pendente.
