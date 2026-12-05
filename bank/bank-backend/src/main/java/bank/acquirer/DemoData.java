package bank.acquirer;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Fills a local bank with demo buyers; accounts come first because every card belongs to one. */
@Component
class DemoData implements ApplicationRunner {

    private final MobileBankAccounts accounts;
    private final PaymentCards cards;

    DemoData(MobileBankAccounts accounts, PaymentCards cards) {
        this.accounts = accounts;
        this.cards = cards;
    }

    @Override
    public void run(ApplicationArguments args) {
        accounts.addDemoAccounts();
        cards.addDemoCards();
    }
}
