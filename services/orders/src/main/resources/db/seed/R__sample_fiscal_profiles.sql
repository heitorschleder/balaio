-- Fiscal data of the three sample sellers (loaded only by compose.yaml), so their sales get Talão invoices.
-- Every company here is sample data. Re-running it never clobbers a talao_issuer_id already stored.
INSERT INTO seller_fiscal_profile (seller_id, cnpj, legal_name, state_registration, uf, regime) VALUES
    ('00000000-0000-4000-b000-000000000001', '28374651000160', 'Casa Aroma Comércio Ltda (sample data)',
     '0012345670011', 'MG', 'SIMPLES_NACIONAL'),
    ('00000000-0000-4000-b000-000000000002', '61728394000193', 'Oficina Norte Ferramentas Ltda (sample data)',
     '151234567', 'PA', 'LUCRO_REAL'),
    ('00000000-0000-4000-b000-000000000003', '22334455000186', 'Fio e Trama Confecções Ltda (sample data)',
     '110042490114', 'SP', 'LUCRO_REAL')
ON CONFLICT (seller_id) DO NOTHING;
