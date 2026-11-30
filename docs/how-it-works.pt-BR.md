# Como funciona

Guia de estudo: o que cada parte faz, por que foi feita assim e o que perguntariam numa entrevista sobre ela.

## Visão geral

O Balaio é um marketplace com vários vendedores. Este primeiro serviço, o `catalog`, guarda vendedores
e produtos no Postgres e oferece busca no OpenSearch. O Postgres é a fonte da verdade. O OpenSearch é
uma projeção, que dá para reconstruir a qualquer momento a partir do banco.

## Vendedores e chaves de API

Um operador cria o vendedor em `POST /admin/sellers`, com um token compartilhado. A resposta traz a
chave de API do vendedor uma única vez. O banco guarda só o SHA-256 da chave. A chave tem cerca de 190
bits aleatórios, então um hash lento (bcrypt) não protege nada a mais e só deixa cada requisição mais lenta.

Um interceptor do Spring MVC em `/seller/**` troca o cabeçalho `Authorization: Bearer bk_test_...`
pelo vendedor. Ele usa o mesmo casamento de caminho do roteamento. Um servlet filter olhando a URI
crua deixaria `/%73eller/products` passar sem chave até o controller, e o interceptor fecha essa porta. Toda
consulta filtra por `seller_id`. Produto de outro vendedor responde 404, e não 403. Com 403 daria
para descobrir que o id existe.

**Pergunta de entrevista:** por que 404 e não 403? Porque 403 confirma que o recurso existe, e isso já
vaza informação entre clientes.

## Produtos e edição concorrente

Cada produto tem `version`, que começa em 1 e sobe a cada alteração. A versão vai no cabeçalho `ETag`.
Para editar, o cliente manda `If-Match` com a versão que leu, e o `UPDATE` só acontece se a versão no
banco ainda for essa:

```sql
UPDATE product SET ..., version = version + 1
WHERE id = ? AND seller_id = ? AND version = ?
```

Se nenhuma linha mudar e o produto existir, alguém editou antes: 412. Sem `If-Match` a resposta é 428.
O teste dispara dez `PUT` em paralelo com a mesma versão. Um passa, nove recebem 412.

**Por que não travar a linha (`SELECT … FOR UPDATE`)?** A edição é feita por uma pessoa e pode levar
minutos. Não dá para segurar um lock de banco esse tempo todo. O lock otimista não segura nada e só
recusa a gravação desatualizada.

**Pedido duplicado:** o SKU é único por vendedor. Repetir o mesmo `POST` (clique duplo, retry depois de
timeout) responde 409 com o id do produto que já existe, então o cliente sabe que a primeira chamada deu certo.

## Busca: outbox, lease e versão externa

Gravar no OpenSearch dentro da requisição quebraria a escrita sempre que o OpenSearch estivesse fora.
E se o commit do Postgres passasse e a gravação no OpenSearch falhasse, o índice ficaria errado sem
ninguém para corrigir.

A solução é uma tabela `search_outbox`, gravada na mesma transação do produto. Uma linha por produto:
se o produto muda várias vezes, a linha só incrementa `generation`.

O indexador roda a cada 500 ms:

1. **Lease.** Marca as linhas devidas com `next_attempt_at = agora + 30 s`, usando
   `FOR UPDATE SKIP LOCKED`, e faz commit na hora. Nenhum lock fica aberto durante a chamada HTTP, e
   duas instâncias não pegam a mesma linha.
2. **Estado atual.** Lê o produto como ele está agora no Postgres, com nome da categoria e do vendedor.
3. **Bulk com versão externa.** Envia ao OpenSearch com `version_type=external` e a `version` do
   produto. Se o índice já tem essa versão ou uma maior, o OpenSearch responde conflito, e isso conta
   como sucesso. Um lote atrasado nunca volta o documento para uma versão velha.
4. **Apagar com cuidado.** Apaga a linha só se `generation` ainda for a que ele pegou. Se o vendedor
   editou o produto no meio do caminho, a linha continua lá e a próxima rodada indexa a versão nova.
5. **Falha.** A linha fica, com `attempts`, `last_error` e espera exponencial (2 s, 4 s, 8 s… até 5 min).

Produtos de qualquer status vão para o índice, e a busca filtra `status = ACTIVE`. Arquivar é só uma
atualização. Não há delete no índice, e por isso não é preciso pensar em tombstones.

Se o alias `products` não existe (volume novo, índice apagado à mão, na subida ou depois), o serviço
primeiro coloca todos os produtos na outbox e faz commit, e só então cria o índice. Na ordem inversa, uma
queda entre os dois passos deixaria um índice vazio que ninguém mais preencheria. Depois de um lote com
falha, o indexador confere o alias de novo na rodada seguinte.

**Pergunta de entrevista:** e se o OpenSearch cair? As escritas continuam, a página do produto
continua (ela lê o Postgres), `/search` responde 503 com `Retry-After`, e a fila esvazia quando ele
volta. Isso foi testado parando o container com o stack de pé.

**Por que não Kafka?** Hoje só o próprio catálogo consome essas mudanças. Quando pedidos e estoque
precisarem delas, a mesma outbox alimenta um relay para o Kafka, como no Vintém.

## Busca em português

O analisador `catalog_text` faz: minúsculas → stemmer leve de português → remoção de acentos. Assim
"cafeteiras" acha "Cafeteira" e "cafe" acha "Café". A consulta usa `fuzziness: AUTO`, então
"furadera" acha "Furadeira". O título pesa três vezes mais que a descrição.

## Facetas

Os filtros de categoria e vendedor vão em `post_filter`, que filtra os resultados depois das
agregações. Cada faceta aplica todos os filtros menos o dela. Quem escolhe "Cozinha" ainda vê quantos
itens existem em "Cafés e chás" e pode trocar de categoria sem voltar.

## Paginação

`page × size` vai até 1000. Paginar fundo com `from` é caro no OpenSearch, e ninguém compra na página 60.
Para ir além, refine a busca.

## Pedidos: carrinho, checkout e pagamento

O serviço `orders` tem banco próprio. Ele lê produtos do catálogo por HTTP (`GET /products/{id}`) e
paga pelo Vintém, usando o SDK Java copiado em `libs/vintem-sdk` (ADR 0004: o SDK não está publicado
em nenhum registro, e a cópia deixa o clone compilar sem credenciais).

**Carrinho.** O id do carrinho funciona como uma chave: quem tem o UUID mexe nele. `PUT` define a
quantidade em vez de somar, então repetir a requisição não muda nada. O preço mostrado é sempre o
atual do catálogo. Produto que saiu de venda continua no carrinho com `available: false` e sem preço.

**Checkout e estoque.** A coluna `stock.available` já desconta o que está reservado, então reservar é
um único `UPDATE stock SET available = available - :q WHERE available >= :q`. Se não atualizou
nenhuma linha, faltou estoque. Com dez checkouts paralelos para três unidades, o Postgres serializa
as atualizações da mesma linha: três passam e sete recebem `409 out-of-stock`. Tudo roda na mesma
transação que cria o pedido. Se uma linha falta, o rollback devolve as unidades já tiradas das outras.
Os produtos são travados sempre em ordem de id, para dois carrinhos com os mesmos produtos não
entrarem em deadlock. Um carrinho vira no máximo um pedido, então o duplo clique no checkout devolve
o mesmo pedido.

## A saga do pedido

Reservar → pagar → confirmar ou compensar (ADR 0005). Não existe transação que cubra o banco local e
o Vintém, então a solução se apoia em três coisas:

1. **Chaves de idempotência determinísticas.** Cada `Idempotency-Key` do comprador vira uma
   *tentativa* (`payment_attempt`). Toda chamada ao Vintém usa uma chave derivada da tentativa:
   `balaio:<tentativa>` para autorizar ou criar o Pix, e `…:capture`, `…:void` e `…:refund` para os
   passos seguintes. Repetir qualquer chamada devolve a primeira resposta do Vintém. Uma chave
   repetida também é reenviada ao Vintém. É assim que "mesma chave, outro cartão" vira `409` sem
   guardar dado de cartão: o Vintém compara a impressão digital do cartão.
2. **Transações curtas, nunca abertas durante HTTP.** Toda mudança de estado trava a linha do
   pedido, depois a da tentativa, grava e solta. Os estados da tentativa só andam para frente
   (`SUBMITTED` → `AUTHORIZED`/`PIX_PENDING` → `SUCCEEDED`/`DECLINED`/… → `REFUNDED`). Uma observação
   atrasada ou repetida (a requisição, o reconciliador e um webhook vendo o mesmo pagamento) não
   desfaz nada.
3. **Um reconciliador.** É um job agendado que pega tentativas vencidas com
   `FOR UPDATE SKIP LOCKED`, com lease de 60 s. Ele termina o que a requisição deixou pela metade:
   - captura que falhou → tenta de novo com a mesma chave;
   - Pix pendente → consulta o Vintém a cada 5 s (o webhook só adianta);
   - resposta perdida na criação: o Pix é recriado com a mesma chave e o mesmo corpo. O cartão não
     pode ser reenviado, porque o número não é guardado. O reconciliador procura então na lista de
     pagamentos do Vintém a descrição `Balaio order <pedido> payment <tentativa>`. Se não achar nada
     em 2 minutos, a requisição nunca chegou: a tentativa vira `FAILED` e o pedido volta a aceitar
     pagamento, inclusive com a mesma chave quando o Vintém voltar. Se o Vintém aparecer depois com um
     pagamento para essa tentativa, a autorização é cancelada ou o valor é estornado;
   - pedido não pago em 15 minutos → `CANCELLED`, estoque devolvido, autorização cancelada (void) e
     Pix pago depois disso estornado.

**Webhooks.** `POST /webhooks/vintem` verifica a assinatura com o SDK sobre os bytes crus do corpo.
Na mesma transação, grava o id do evento em `webhook_event` (`ON CONFLICT DO NOTHING`) e aplica a
transição. Reentrega com o mesmo id não faz nada. Se a aplicação falha, o rollback apaga o registro
do evento e o Vintém tenta de novo. O webhook é atalho, não dependência: sem ele, o polling chega ao
mesmo estado.

**Relógio.** Os horários de "verificar de novo" (`next_check_at`) usam o relógio do Postgres, o mesmo
que o `claimDue` compara. O relógio da JVM e o do container podiam divergir alguns milissegundos, e
"vencido agora" deixava de estar vencido.

**Perguntas de entrevista que este código responde**
- Como evitar cobrança dupla num duplo clique? Mesma chave → mesma tentativa → mesma chave no Vintém.
- E se o Vintém cobrar e a resposta se perder? O reconciliador acha o pagamento pela descrição e
  segue a saga. Se o comprador repetir a requisição, o Vintém devolve a primeira resposta.
- Como não vender a mesma última unidade duas vezes? `UPDATE` condicional numa linha só, na
  transação do pedido.
- Por que orquestração e não eventos? O fluxo cabe num serviço, o Vintém fala HTTP, e ainda não há
  outro consumidor. Kafka entra quando estoque e entregas virarem serviços próprios.

## Loja e painel do vendedor (`apps/web`)

Um app Next.js só, com duas áreas: a loja em `/` e o painel do vendedor em `/seller`. O navegador
fala só com esse app; quem chama catálogo e pedidos é o servidor do Next (ADR 0006).

**Leitura e escrita.** As páginas são server components: buscam os dados no catálogo ou no serviço
de pedidos e devolvem HTML pronto. Toda escrita (pôr no carrinho, fechar o pedido, pagar, salvar um
produto) é uma server action, uma função que roda no servidor e é chamada pelo `<form action>`. Os
serviços Java não ficam expostos ao navegador e não precisam de CORS.

**Cookies.** O id do carrinho e a chave do vendedor ficam em cookies httpOnly: o JavaScript da
página não os lê. O cookie do vendedor vale só em `/seller` e é `SameSite=Strict`. No login, a chave
é conferida em `GET /seller/me`, rota criada no catálogo para isso. Se o catálogo recusar a chave
depois (401), a sessão acaba. Uma página que está renderizando não pode mudar cookie no Next, então
ela redireciona para `/seller/session/end`, um route handler que apaga o cookie.

**Pagamento sem cobrança dupla.** A página do pedido gera uma Idempotency-Key ao renderizar e a guarda
no estado da action do formulário (`useActionState`). Um duplo clique ou um reenvio manda a mesma
chave, e o serviço de pedidos cobra no máximo uma vez. Quando o cartão é recusado, aquele pagamento
acabou: a action devolve uma chave nova, e o próximo cartão é um pagamento novo. Se a resposta não
chega (timeout, 503), o pedido já está `PAYMENT_PENDING`: a página diz que o resultado está pendente
e se atualiza, e o serviço de pedidos recusa outro pagamento até o reconciliador resolver o
primeiro. O botão fica desabilitado enquanto a action roda.

**Voltar ao pedido.** O cookie do carrinho continua apontando para o carrinho depois do checkout.
Quem fecha a aba para pagar o Pix no banco volta pelo carrinho, que mostra o link do pedido. A
página do pedido mostra o número completo com um botão de copiar. Ids que vêm da URL são checados
como UUID antes de entrar na URL de um serviço, então um `..` nunca vira outro caminho.

**Formulário que volta vazio.** O React 19 limpa o formulário depois de cada action. Depois de uma
recusa, o app devolve validade e nome do cartão para preencher de novo, nunca número nem CVC. No
formulário de produto, os campos são remontados a cada resposta (um contador de revisão como `key`),
porque o reset não restaura o valor novo de um `<select>`.

**Edição concorrente no painel.** A página de edição guarda a versão do produto num campo escondido
e salva com `If-Match: "<versão>"`. Se outra aba salvou antes, o catálogo responde 412, nada é
sobrescrito e a tela mostra "mudou desde que você abriu", com um link para recarregar.

**Pix.** Enquanto o pagamento está pendente, um componente cliente chama `router.refresh()` a cada
5 segundos. Quando o banco do sandbox paga, o reconciliador confirma o pedido e a página mostra
"Pago por Pix" sozinha.

**Falhas.** Busca fora do ar (OpenSearch) vira um aviso na página, não um erro 500. Pedidos fora do ar
somem do contador do carrinho no cabeçalho, e o carrinho e o botão de adicionar explicam o problema.
Com o catálogo fora do ar, o painel do vendedor mostra o aviso dentro do layout: um erro lançado
pelo layout não cai no `error.tsx` do próprio segmento, por isso o layout trata o erro sozinho.

**Perguntas de entrevista que este código responde**
- Onde fica a chave de API do vendedor? Num cookie httpOnly; só o servidor do Next a lê e a envia ao
  catálogo.
- Por que a chave de idempotência nasce no servidor e não no clique? Para que reenviar o mesmo
  formulário reuse a chave, e para que uma recusa troque a chave de propósito.
- Por que um app e não dois? As duas áreas usam os mesmos tokens, o mesmo cliente HTTP e o mesmo
  catálogo; dois builds seriam duplicação sem ganho.
