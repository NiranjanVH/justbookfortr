package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.engine.TrailingSlEngine
import com.example.data.model.CoinDcxPosition
import com.example.data.model.TrailingConfig
import com.example.data.model.TrailingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Anu", appName)
  }

  @Test
  fun `test roi calculation for long and short positions`() {
    // LONG: entry 100, live 110, leverage 10x -> 10% * 10 = +100% ROI
    val longRoi = TrailingSlEngine.calculateRoi(100.0, 110.0, "LONG", 10.0)
    assertEquals(100.0, longRoi, 0.001)

    // SHORT: entry 100, live 90, leverage 10x -> 10% * 10 = +100% ROI
    val shortRoi = TrailingSlEngine.calculateRoi(100.0, 90.0, "SHORT", 10.0)
    assertEquals(100.0, shortRoi, 0.001)
  }

  @Test
  fun `test price for target roi`() {
    // LONG: entry 100, leverage 10x, target ROI -5% -> price should be 99.5
    val baseSlLong = TrailingSlEngine.priceForTargetRoi(100.0, "LONG", 10.0, -5.0)
    assertEquals(99.5, baseSlLong, 0.001)

    // SHORT: entry 100, leverage 10x, target ROI -5% -> price should be 100.5
    val baseSlShort = TrailingSlEngine.priceForTargetRoi(100.0, "SHORT", 10.0, -5.0)
    assertEquals(100.5, baseSlShort, 0.001)
  }

  @Test
  fun `test tiered trailing evaluation locks profits`() {
    val position = CoinDcxPosition(
      id = "pos123",
      pair = "B-BTC_USDT",
      side = "buy",
      avgPrice = "50000.0",
      activePos = "0.02",
      leverage = "10"
    )

    // Price rises to 52000 -> 4% price gain * 10x = 40% ROI
    // At 40% ROI, target reserved ROI is 40% * 0.80 = 32% ROI
    val plan = TrailingSlEngine.evaluateTrailingPlan(
      position = position,
      livePrice = 52000.0,
      config = TrailingConfig()
    )

    assertTrue(plan.currentRoi >= 40.0)
    assertEquals(TrailingStatus.TIERED_LOCKED, plan.status)
    assertTrue(plan.isSlChangeRecommended)
    assertTrue(plan.proposedSl > position.entryPrice)
  }

  @Test
  fun `test CoinDcxPosition parses successfully when mark_price is null`() {
    val moshi = com.squareup.moshi.Moshi.Builder()
      .add(com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory())
      .build()
    val adapter = moshi.adapter(CoinDcxPosition::class.java)

    // JSON snippet with mark_price as null, exactly like CoinDCX returns
    val json = """
      {
        "id": "pos_999",
        "pair": "B-ETH_USDT",
        "side": "buy",
        "active_pos": "0.5",
        "avg_price": "3000.0",
        "mark_price": null,
        "leverage": "5",
        "active_pnl": "12.5",
        "locked_user_margin": "300.0",
        "settlement_currency_avg_price": "1.0",
        "margin_currency_short_name": "USDT",
        "stop_loss_trigger": null
      }
    """.trimIndent()

    val parsed = adapter.fromJson(json)
    org.junit.Assert.assertNotNull(parsed)
    assertEquals("pos_999", parsed?.id)
    assertEquals(0.0, parsed?.currentMarkPrice ?: -1.0, 0.001)
    assertEquals(0.5, parsed?.quantity ?: -1.0, 0.001)
    assertEquals("ETHUSDT", parsed?.normalizedSymbol)
  }

  @Test
  fun `test CoinDcx candles parsing order and structure`() {
    val json = """
      [
        {"open": 100.0, "high": 105.0, "low": 98.0, "close": 104.0, "time": 1788856500000},
        {"open": 98.0, "high": 101.0, "low": 96.0, "close": 100.0, "time": 1788856440000}
      ]
    """.trimIndent()
    val jsonArray = org.json.JSONArray(json)
    val highs = mutableListOf<Double>()
    val lows = mutableListOf<Double>()
    val closes = mutableListOf<Double>()

    // Reverse iteration to ensure chronological order (oldest first)
    for (i in (jsonArray.length() - 1) downTo 0) {
      val candle = jsonArray.optJSONObject(i) ?: continue
      val high = candle.optDouble("high", -1.0)
      val low = candle.optDouble("low", -1.0)
      val close = candle.optDouble("close", -1.0)
      highs.add(high)
      lows.add(low)
      closes.add(close)
    }

    assertEquals(2, highs.size)
    // Oldest candle first:
    assertEquals(101.0, highs[0], 0.001)
    assertEquals(105.0, highs[1], 0.001)
  }

  @Test
  fun `test CoinDcxPosition actualPositionId correctly resolves id and position_id`() {
    val posWithId = CoinDcxPosition(id = "pos_abc_123", pair = "B-BTC_USDT")
    assertEquals("pos_abc_123", posWithId.actualPositionId)
    assertEquals("pos_abc_123", posWithId.safeId)

    val posWithPositionId = CoinDcxPosition(positionId = "pos_xyz_789", pair = "B-SOL_USDT")
    assertEquals("pos_xyz_789", posWithPositionId.actualPositionId)
    assertEquals("pos_xyz_789", posWithPositionId.safeId)

    val posWithoutId = CoinDcxPosition(pair = "B-ETH_USDT")
    assertEquals(null, posWithoutId.actualPositionId)
    assertEquals("B-ETH_USDT", posWithoutId.safeId)
  }

  @Test
  fun `test create_tpsl payload JSON structure`() {
    val positionId = "pos_live_001"
    val stopPrice = 64120.50
    val formattedSl = java.math.BigDecimal.valueOf(stopPrice).stripTrailingZeros().toPlainString()

    val slObj = org.json.JSONObject().apply {
      put("stop_price", formattedSl)
      put("order_type", "stop_market")
    }
    val payload = org.json.JSONObject().apply {
      put("timestamp", 1725780000L)
      put("id", positionId)
      put("stop_loss", slObj)
    }

    assertEquals("pos_live_001", payload.getString("id"))
    assertEquals(1725780000L, payload.getLong("timestamp"))
    val sl = payload.getJSONObject("stop_loss")
    assertEquals("64120.5", sl.getString("stop_price"))
    assertEquals("stop_market", sl.getString("order_type"))
  }

  @Test
  fun `test TrailingConfig autoExecuteSl and interval configurations`() {
    val defaultConfig = TrailingConfig()
    assertEquals(false, defaultConfig.autoExecuteSl)
    assertEquals(10, defaultConfig.pollIntervalSeconds)
    assertEquals(true, defaultConfig.autoTrailingEnabled)

    val customConfig = TrailingConfig(
      autoExecuteSl = true,
      pollIntervalSeconds = 5,
      autoTrailingEnabled = true
    )
    assertTrue(customConfig.autoExecuteSl)
    assertEquals(5, customConfig.pollIntervalSeconds)
    assertTrue(customConfig.autoTrailingEnabled)
  }

  @Test
  fun `test AppPreferences persists autoExecuteSl and pollInterval`() {
    val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
    val prefs = com.example.data.preferences.AppPreferences(context)

    prefs.isAutoExecuteSlEnabled = true
    prefs.pollIntervalSeconds = 15

    val config = prefs.getTrailingConfig()
    assertTrue(config.autoExecuteSl)
    assertEquals(15, config.pollIntervalSeconds)

    // Reset back
    prefs.isAutoExecuteSlEnabled = false
    prefs.pollIntervalSeconds = 10
    val resetConfig = prefs.getTrailingConfig()
    assertFalse(resetConfig.autoExecuteSl)
    assertEquals(10, resetConfig.pollIntervalSeconds)
  }
}
