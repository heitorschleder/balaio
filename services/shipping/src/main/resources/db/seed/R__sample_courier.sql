-- Sample courier for the compose sandbox (loaded only by compose.yaml). Its API key is a documented
-- sandbox value: ck_test_SampleCourierJoaoSandbox00000001 (only the SHA-256 is stored).
INSERT INTO courier (id, name, api_key_hash, key_hint) VALUES
    ('00000000-0000-4000-c000-000000000001', 'João Entregador (sample)', 'eb5864cbc85d99d87bde699a86b8c475854dc60916a7aa7ab2c82f6f545e6181', '0001')
ON CONFLICT (id) DO NOTHING;
