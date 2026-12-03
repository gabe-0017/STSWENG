package ph.civiccare.domain.discount;

import java.math.BigDecimal;

/** Totals shown on an establishment's overview. */
public record DiscountSummary(long totalTransactions, long transactionsToday, BigDecimal totalDiscountGiven) {
}
