package io.rollingstart;

// 2.0: what building a powertrain brought in and cost in a season: the series' payment to
// its makers, what other organizations' teams paid for it, and the cost of building it.
public record PowertrainFinances(long powertrainId, long seriesPayment, int customers, long sales, long costs) {
    public PowertrainFinances {
        if(seriesPayment < 0 || customers < 0 || sales < 0 || costs < 0)
            throw new IllegalArgumentException("Amounts must not be negative");
    }

    public long net(){
        return seriesPayment + sales - costs;
    }
}
