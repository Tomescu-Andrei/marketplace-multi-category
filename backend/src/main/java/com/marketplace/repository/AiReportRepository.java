package com.marketplace.repository;

import com.marketplace.dto.AiReport.Outcome;
import com.marketplace.dto.AiReport.Segment;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

import static com.marketplace.jooq.Tables.*;
import static org.jooq.impl.DSL.*;

@Repository
public class AiReportRepository {
    private final DSLContext dsl;

    public AiReportRepository(DSLContext dsl) { this.dsl = dsl; }

    public List<Segment> segments() {
        var f = LOCAL_FORECASTS;
        var l = LISTINGS;
        var m = LOCAL_FORECAST_METRICS;
        var latency = field("percentile_disc(0.95) within group (order by {0})", BigDecimal.class, f.INFERENCE_US);
        return dsl.select(CATEGORIES.NAME, l.LISTING_TYPE, l.CURRENCY, f.MODEL_VERSION, count(), count(f.PREDICTION),
                        latency, coalesce(m.SOLD, 0L), coalesce(m.PREDICTED, 0L), m.MAE, m.RMSE, m.R_SQUARED)
                .from(f).join(l).on(l.ID.eq(f.LISTING_ID)).join(CATEGORIES).on(CATEGORIES.ID.eq(l.CATEGORY_ID))
                .leftJoin(m).on(m.MODEL_VERSION.eq(f.MODEL_VERSION).and(m.CATEGORY_ID.eq(l.CATEGORY_ID))
                        .and(m.LISTING_TYPE.eq(l.LISTING_TYPE)).and(m.CURRENCY.eq(l.CURRENCY)))
                .groupBy(CATEGORIES.ID, CATEGORIES.NAME, l.LISTING_TYPE, l.CURRENCY, f.MODEL_VERSION,
                        m.SOLD, m.PREDICTED, m.MAE, m.RMSE, m.R_SQUARED)
                .orderBy(m.PREDICTED.desc().nullsLast(), count().desc(), CATEGORIES.NAME)
                .fetch(org.jooq.Records.mapping(Segment::new));
    }

    public List<Outcome> recent() {
        var f = LOCAL_FORECASTS;
        var l = LISTINGS;
        return dsl.select(CATEGORIES.NAME, l.LISTING_TYPE, l.CURRENCY, f.MODEL_VERSION, l.SOLD_AT, f.PREDICTION, l.FINAL_PRICE)
                .from(f).join(l).on(l.ID.eq(f.LISTING_ID)).join(CATEGORIES).on(CATEGORIES.ID.eq(l.CATEGORY_ID))
                .where(l.SOLD_AT.gt(f.PREDICTED_AT), f.PREDICTION.isNotNull())
                .orderBy(l.SOLD_AT.desc(), l.ID.desc()).limit(250)
                .fetch(org.jooq.Records.mapping(Outcome::new));
    }
}
