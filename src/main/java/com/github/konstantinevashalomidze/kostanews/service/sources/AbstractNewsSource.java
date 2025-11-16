package com.github.konstantinevashalomidze.kostanews.service.sources;

import lombok.Data;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.client.RestTemplate;

@Data
public abstract class AbstractNewsSource implements NewsSource {
    protected final Logger logger = LoggerFactory.getLogger(getClass());

    @Autowired
    protected RestTemplate restTemplate;

    protected boolean enabled = true;

    @Override
    public boolean isEnabled() {
        return enabled;
    }

}
