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
