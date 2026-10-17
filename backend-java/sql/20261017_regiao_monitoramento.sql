-- Regiao do monitoramento (17/10/2026), no Supabase. Ver Regiao.java e doc.md, "Precos por regiao".
--
-- favorites.region: em qual mercado o jogo e monitorado ('BR' = real, 'US' = dolar). A meta
-- (target_price) e um valor nessa moeda, e o alerta de queda compara com o preco dessa regiao.
-- price_notifications.region: a regiao do alerta, pro site mostrar o preco na moeda certa.
--
-- Pode aplicar ANTES do deploy: com DEFAULT 'BR' o backend antigo (que nao conhece a coluna)
-- continua gravando, e tudo que existe hoje e mesmo do Brasil. Idempotente.

ALTER TABLE public.favorites ADD COLUMN IF NOT EXISTS region text NOT NULL DEFAULT 'BR';
ALTER TABLE public.price_notifications ADD COLUMN IF NOT EXISTS region text NOT NULL DEFAULT 'BR';

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'favorites_region_check') THEN
    ALTER TABLE public.favorites ADD CONSTRAINT favorites_region_check CHECK (region IN ('BR', 'US'));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'price_notifications_region_check') THEN
    ALTER TABLE public.price_notifications ADD CONSTRAINT price_notifications_region_check CHECK (region IN ('BR', 'US'));
  END IF;
END $$;
