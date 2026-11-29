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
