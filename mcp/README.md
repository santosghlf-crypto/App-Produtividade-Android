# Agente MCP — Produtividade Android

A sessão local é opcional, fica desligada por padrão e só aceita conexões em 127.0.0.1. Não há sincronização com servidor remoto. O cliente MCP roda no computador; o telefone continua sendo a fonte dos dados. Não há suporte a ChatGPT na nuvem nesta versão.

## Conexão USB
1. Instale Python 3 e Android Platform Tools (adb) no computador. Ative a depuração USB no Android e autorize somente seu computador.
2. Abra Produtividade > Mais opções > Agente MCP. Ative a sessão; edição é opcional e pode ser revogada na tela. Deixe o aplicativo aberto e desbloqueado.
3. No computador, execute:
   adb devices
   adb forward tcp:18765 tcp:18765
4. Copie a chave exibida pelo app. Configure o cliente MCP de desktop para iniciar o script abaixo usando stdio. O token só vale para essa sessão. Nunca salve o token no GitHub ou envie para terceiros.
5. Ao terminar, encerre a sessão pelo app, remova o redirecionamento com adb forward --remove tcp:18765 e desative a depuração USB se não precisar dela.

Exemplo de configuração de cliente MCP compatível com stdio (ajuste o caminho, o executável Python e a chave):

```json
{
  "mcpServers": {
    "produtividade": {
      "command": "python3",
      "args": [
        "/caminho/App-Produtividade-Android/mcp/bridge.py"
      ],
      "env": {
        "PRODUTIVIDADE_TOKEN": "CHAVE_TEMPORARIA_DO_APP"
      }
    }
  }
}
```

O servidor implementa a negociação de versões MCP legadas até 2025-11-25. Não é um endpoint HTTP público. Ferramentas: status, list_items, get_item, create_item, edit_item, set_done, move_item. Nenhuma exclusão, restauração ou alteração de permissões via MCP. A sessão para quando o app sai do primeiro plano; é preciso obter outra chave ao reativar. Não configure encaminhamento de porta para a internet. Alarmes continuam sujeitos às permissões do Android. Teste integrado via USB e cliente real ainda necessário.
