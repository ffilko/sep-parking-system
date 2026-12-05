-- Card and QR payments end in the same kind of result, so the table is not named after QR.
ALTER TABLE qr_payment_results RENAME TO payment_results;
