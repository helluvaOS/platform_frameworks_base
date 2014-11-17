package com.android.multidexlegacytestapp.annotation;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@Retention(RetentionPolicy.RUNTIME)
public @interface TestAnnotation3 {
    public enum Value {
        V1,
        V2;

      }

  Value value();
}
