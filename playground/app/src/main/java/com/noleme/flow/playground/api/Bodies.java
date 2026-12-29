package com.noleme.flow.playground.api;

import jakarta.ws.rs.ext.Provider;
import jakarta.ws.rs.ext.ReaderInterceptor;
import jakarta.ws.rs.ext.ReaderInterceptorContext;

import java.io.IOException;

/** Refuses {@code null} where a request takes settings: no resource has to look for it. */
@Provider
public final class Bodies implements ReaderInterceptor
{
    @Override
    public Object aroundReadFrom(ReaderInterceptorContext context) throws IOException
    {
        var body = context.proceed();
        if (body == null && context.getType().isRecord())
            throw new InvalidBody("This takes an object in JSON, but got nothing");
        return body;
    }
}
