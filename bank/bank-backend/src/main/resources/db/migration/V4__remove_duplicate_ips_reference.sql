-- Earlier versions stored the same reference in both RO and RP.
UPDATE acquirer_payments
SET qr_content = regexp_replace(
    qr_content,
    '\|RO:([A-Za-z0-9]{19})\|RP:\1(\||$)',
    '|RP:\1\2'
)
WHERE qr_content LIKE 'K:EK|%'
  AND qr_content ~ '\|RO:([A-Za-z0-9]{19})\|RP:\1(\||$)';
