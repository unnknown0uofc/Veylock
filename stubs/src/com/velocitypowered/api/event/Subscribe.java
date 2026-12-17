package com.velocitypowered.api.event;
import java.lang.annotation.*;
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Subscribe {
  PostOrder order() default PostOrder.NORMAL;
  short priority() default 0;
  boolean async() default true;
}
