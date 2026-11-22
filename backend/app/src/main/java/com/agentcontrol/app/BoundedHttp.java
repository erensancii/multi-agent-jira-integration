package com.agentcontrol.app;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class BoundedHttp {
    private BoundedHttp() {}

    static HttpResponse<byte[]> send(HttpClient client, HttpRequest request, int maxBytes)
            throws IOException, InterruptedException {
        long timeout = request.timeout().orElseThrow().toNanos();
        var response = client.sendAsync(request, info -> new LimitedBody(maxBytes));
        try {
            return response.get(timeout, TimeUnit.NANOSECONDS);
        } catch (TimeoutException failure) {
            response.cancel(true);
            throw new HttpTimeoutException("Timed out receiving the HTTP response");
        } catch (InterruptedException interrupted) {
            response.cancel(true);
            throw interrupted;
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof IOException io) throw io;
            throw new IOException("HTTP exchange failed", failure.getCause());
        }
    }

    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> bytes = HttpResponse.BodySubscribers.ofByteArray();
        private int remaining;
        private Flow.Subscription subscription;
        private boolean finished;

        LimitedBody(int maxBytes) {
            remaining = maxBytes;
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return bytes.getBody();
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            bytes.onSubscribe(subscription);
        }

        @Override
        public void onNext(List<ByteBuffer> chunk) {
            if (finished) return;
            for (ByteBuffer buffer : chunk) {
                if (buffer.remaining() > remaining) {
                    finished = true;
                    subscription.cancel();
                    bytes.onError(new IOException("HTTP response exceeded its byte limit"));
                    return;
                }
                remaining -= buffer.remaining();
            }
            bytes.onNext(chunk);
        }

        @Override
        public void onError(Throwable error) {
            if (finished) return;
            finished = true;
            bytes.onError(error);
        }

        @Override
        public void onComplete() {
            if (finished) return;
            finished = true;
            bytes.onComplete();
        }
    }
}
