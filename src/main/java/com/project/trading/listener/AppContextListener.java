package com.project.trading.listener;

import com.project.trading.marketdata.model.MarketDataSource;
import com.project.trading.marketdata.model.MarketQuote;
import com.project.trading.marketdata.provider.MarketDataListener;
import com.project.trading.marketdata.service.MarketDataConnectionManager;
import com.project.trading.order.engine.PaperExecutionEngine;
import com.project.trading.order.service.OrderExpiryService;
import com.project.trading.service.CandleEngine;
import com.project.trading.service.CandleService;
import com.project.trading.simulator.PriceSimulator;
import com.project.trading.util.DBConnection;
import com.project.trading.util.DatabaseMigrator;
import com.project.trading.util.LoginRateLimiter;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.annotation.WebListener;

@WebListener
public class AppContextListener implements ServletContextListener {

    public static final String SIMULATOR_ATTR = "priceSimulator";

    @Override
    public void contextInitialized(ServletContextEvent sce) {
        DatabaseMigrator.migrate();
        new CandleService().seedInitialDataIfEmpty();
        
        // Connect CandleEngine to MarketDataConnectionManager
        MarketDataConnectionManager.getInstance().addGlobalListener(new MarketDataListener() {
            @Override
            public void onQuote(MarketQuote quote) {
                CandleEngine.getInstance().onMarketQuote(quote);
            }
        });

        // Start Simulated Execution Engine, DAY Order Expiry Service, and Rate Limiter Eviction
        PaperExecutionEngine.getInstance().start();
        OrderExpiryService.getInstance().start(30);
        LoginRateLimiter.getInstance().startEviction(300);

        // Start CandleEngine flusher; only run PriceSimulator in explicit SIMULATED_STREAM mode
        if (!CandleEngine.getInstance().isRunning()) {
            CandleEngine.getInstance().start(10);
        }
        if (MarketDataConnectionManager.getInstance().getSourceType() == MarketDataSource.SIMULATED_STREAM) {
            PriceSimulator simulator = new PriceSimulator();
            simulator.start(3); // Controlled 3-second simulation interval
            sce.getServletContext().setAttribute(SIMULATOR_ATTR, simulator);
        }
    }

    @Override
    public void contextDestroyed(ServletContextEvent sce) {
        Object attr = sce.getServletContext().getAttribute(SIMULATOR_ATTR);
        if (attr instanceof PriceSimulator) {
            ((PriceSimulator) attr).shutdownNow();
        }
        LoginRateLimiter.getInstance().shutdown();
        OrderExpiryService.getInstance().stop();
        PaperExecutionEngine.getInstance().stop();
        MarketDataConnectionManager.getInstance().shutdown();
        CandleEngine.getInstance().stop();
        DBConnection.closePool();
    }
}
