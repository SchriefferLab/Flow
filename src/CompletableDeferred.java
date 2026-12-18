package kotlinx.coroutines;
import java.util.concurrent.*;
public class CompletableDeferred {
 public final CompletableFuture<Object> done=new CompletableFuture<>();
 public boolean complete(Object o){return done.complete(o);}
 public boolean completeExceptionally(Throwable t){return done.completeExceptionally(t);}
}
