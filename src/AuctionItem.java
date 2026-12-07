import java.sql.ResultSet;
import java.sql.SQLException;

/** Snapshot server untuk satu barang. Deadline absolut tetap berlaku setelah restart. */
final class AuctionItem extends ItemInfo {
    final long deadline, reserve;
    final int duration;

    AuctionItem(ResultSet r) throws SQLException {
        id = r.getString("id");
        name = r.getString("name");
        category = r.getString("category");
        condition = r.getString("item_condition");
        description = r.getString("description");
        price = r.getLong("price");
        startPrice = r.getLong("start_price");
        increment = r.getLong("increment");
        reserve = r.getLong("reserve");
        reservePrice = reserve;
        durationSeconds = r.getInt("duration");
        scheduledAt = r.getLong("scheduled_at");
        extendWindow = r.getInt("extend_window");
        extendSeconds = r.getInt("extend_seconds");
        leader = r.getString("leader");
        if (leader == null) leader = "";
        leaderLabel = ItemInfo.person(leader, r.getString("display_name"));
        status = r.getString("status");
        duration = r.getInt("duration");
        deadline = r.getLong("deadline");
        bidCount = r.getInt("bid_count");
        version = r.getLong("version");
        round = r.getInt("round_no");
        nextMin = price + increment;
        reserveState = reserve == 0 ? "NONE" : bidCount > 0 && price >= reserve ? "MET" : "NOT_MET";
    }

    int seconds(long now) {
        return (int) Math.max(0, (deadline - now + 999) / 1000);
    }

    String serialize(long now) {
        return String.join(
                ";",
                id,
                name,
                category,
                condition,
                "" + price,
                leader,
                status,
                "" + seconds(now),
                "" + bidCount,
                "" + startPrice,
                "" + increment,
                "" + nextMin,
                reserveState,
                description,
                "" + version,
                leaderLabel,
                 ""+durationSeconds,""+scheduledAt,""+extendWindow,""+extendSeconds,""+now,""+round);
    }

    void checkBid(String bidder, long amount, long now) {
        if (!isLive() || now >= deadline)
            throw new IllegalArgumentException("Lelang sudah ditutup.");
        if (leader.equals(bidder))
            throw new IllegalArgumentException("Anda sudah memimpin di barang ini.");
        if (nextMin > MAX_MONEY)
            throw new IllegalArgumentException("Kenaikan berikutnya melebihi batas nominal lelang.");
        if (amount < nextMin || amount > Math.min(MAX_MONEY, nextMin * 10))
            throw new IllegalArgumentException(
                    "Bid di luar rentang. Minimal "
                            + rupiah(nextMin)
                            + ", maksimal "
                            + rupiah(Math.min(MAX_MONEY, nextMin * 10))
                            + ".");
    }
}
