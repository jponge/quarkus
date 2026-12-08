package io.quarkus.mutiny.deployment;

import java.io.IOException;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;

import org.jboss.logging.Logger;

import io.quarkus.bootstrap.classloading.QuarkusClassLoader;
import io.quarkus.core.Phase;
import io.quarkus.core.deployment.service.ServiceRegistrar;
import io.quarkus.deployment.GeneratedClassGizmo2Adaptor;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.GeneratedClassBuildItem;
import io.quarkus.deployment.builditem.GeneratedResourceBuildItem;
import io.quarkus.deployment.builditem.GeneratedServiceProviderBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ConstantBootstrapBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.deployment.util.ServiceUtil;
import io.quarkus.gizmo2.ClassOutput;
import io.quarkus.gizmo2.Expr;
import io.quarkus.gizmo2.Gizmo;
import io.quarkus.gizmo2.desc.ConstructorDesc;
import io.quarkus.gizmo2.desc.MethodDesc;
import io.quarkus.mutiny.deployment.MutinyInterceptorBuildItem.InterceptorKind;
import io.quarkus.mutiny.runtime.MutinyConfig;
import io.quarkus.mutiny.runtime.MutinyInfrastructure;
import io.quarkus.mutiny.runtime.MutinyInterceptorFactory;

/**
 * Build steps for configuring the Mutiny infrastructure.
 */
public class MutinyProcessor {

    private static final Logger log = Logger.getLogger(MutinyProcessor.class);

    private static final String GENERATED_FACTORY_CLASS = "io.quarkus.mutiny.runtime.generated.MutinyInterceptorFactoryImpl";

    private static final MethodDesc LIST_OF_0 = MethodDesc.of(List.class, "of", List.class);

    @BuildStep
    void discoverInterceptors(BuildProducer<MutinyInterceptorBuildItem> producer) throws IOException {
        ClassLoader cl = Thread.currentThread().getContextClassLoader();
        for (InterceptorKind kind : InterceptorKind.values()) {
            Set<String> classNames = ServiceUtil.classNamesNamedIn(cl,
                    "META-INF/services/" + kind.serviceTypeName());
            for (String className : classNames) {
                if (QuarkusClassLoader.isClassPresentAtRuntime(className)) {
                    producer.produce(new MutinyInterceptorBuildItem(kind, className));
                    log.debugf("Discovered Mutiny %s: %s", kind, className);
                }
            }
        }
    }

    /**
     * Generate a {@link MutinyInterceptorFactory} implementation that instantiates
     * interceptors and decorators via direct {@code new} calls, avoiding runtime reflection.
     */
    @BuildStep
    void generateInterceptorFactory(
            List<MutinyInterceptorBuildItem> interceptorBuildItems,
            BuildProducer<GeneratedClassBuildItem> generatedClasses,
            BuildProducer<GeneratedResourceBuildItem> generatedResources,
            BuildProducer<GeneratedServiceProviderBuildItem> generatedServiceProviders,
            BuildProducer<ConstantBootstrapBuildItem> constantBootstraps,
            BuildProducer<ReflectiveClassBuildItem> reflectiveClass) {

        List<String> uniNames = classNamesOfKind(interceptorBuildItems, InterceptorKind.UNI_INTERCEPTOR);
        List<String> multiNames = classNamesOfKind(interceptorBuildItems, InterceptorKind.MULTI_INTERCEPTOR);
        List<String> decoratorNames = classNamesOfKind(interceptorBuildItems, InterceptorKind.CALLBACK_DECORATOR);

        ClassOutput classOutput = new GeneratedClassGizmo2Adaptor(generatedClasses, generatedResources,
                generatedServiceProviders, constantBootstraps, true);
        Gizmo gizmo = Gizmo.create(classOutput);

        gizmo.class_(GENERATED_FACTORY_CLASS, cc -> {
            cc.implements_(MutinyInterceptorFactory.class);

            cc.constructor(ctor -> {
                ctor.public_();
                ctor.body(b0 -> {
                    b0.invokeSpecial(ConstructorDesc.of(Object.class), ctor.this_());
                    b0.return_();
                });
            });

            cc.method("uniInterceptors", mc -> {
                mc.public_();
                mc.returning(List.class);
                mc.body(b0 -> {
                    b0.return_(createInterceptorList(b0, uniNames));
                });
            });

            cc.method("multiInterceptors", mc -> {
                mc.public_();
                mc.returning(List.class);
                mc.body(b0 -> {
                    b0.return_(createInterceptorList(b0, multiNames));
                });
            });

            cc.method("callbackDecorators", mc -> {
                mc.public_();
                mc.returning(List.class);
                mc.body(b0 -> {
                    b0.return_(createInterceptorList(b0, decoratorNames));
                });
            });
        });

        // The generated factory is instantiated at STATIC_INIT via Class.forName — reflection
        // happens at build time (baked into native image heap), not at runtime.
        reflectiveClass.produce(ReflectiveClassBuildItem.builder(GENERATED_FACTORY_CLASS).constructors().build());
    }

    /**
     * Instantiate the generated interceptor factory at STATIC_INIT.
     * In native mode, the factory instance is baked into the image heap,
     * so no reflection occurs at runtime.
     */
    @BuildStep
    void staticInitFactory(ServiceRegistrar registrar) {
        registrar
                .forService("io.quarkus.mutiny.static-init")
                .atPhase(Phase.STATIC_INIT)
                .onStart(ctx -> {
                    try {
                        MutinyInterceptorFactory factory = (MutinyInterceptorFactory) Class
                                .forName(GENERATED_FACTORY_CLASS, true,
                                        Thread.currentThread().getContextClassLoader())
                                .getConstructor().newInstance();
                        MutinyInfrastructure.setFactory(factory);
                    } catch (ReflectiveOperationException e) {
                        throw new IllegalStateException(
                                "Failed to instantiate generated Mutiny interceptor factory", e);
                    }
                });
    }

    /**
     * Bootstrap the Mutiny infrastructure at runtime with the Quarkus-managed executor
     * and configurable buffer sizes. The interceptor factory was already set at STATIC_INIT.
     *
     * @param registrar the service registrar
     * @param config buffer size configuration
     * @return a build item signaling that Mutiny runtime initialization is complete
     */
    @BuildStep
    MutinyRuntimeInitBuildItem runtimeInit(
            ServiceRegistrar registrar,
            MutinyConfig config) {

        int overflowBufferSize = config.bufferSize().overflowDefault();
        int bufferSizeXs = config.bufferSize().xs();
        int bufferSizeS = config.bufferSize().s();

        registrar
                .forService("io.quarkus.mutiny.runtime-init")
                .atPhase(Phase.INFRASTRUCTURE)
                .require(ScheduledExecutorService.class)
                .after("io.quarkus.mutiny.static-init")
                .onStart((ctx, executor) -> MutinyInfrastructure.bootstrap(
                        executor, overflowBufferSize, bufferSizeXs, bufferSizeS));

        return new MutinyRuntimeInitBuildItem();
    }

    private static Expr createInterceptorList(
            io.quarkus.gizmo2.creator.BlockCreator b,
            List<String> classNames) {
        if (classNames.isEmpty()) {
            return b.invokeStatic(LIST_OF_0);
        }
        Expr[] instances = new Expr[classNames.size()];
        for (int i = 0; i < classNames.size(); i++) {
            instances[i] = b.new_(ConstructorDesc.of(ClassDesc.of(classNames.get(i))));
        }
        return b.invokeStatic(MethodDesc.of(List.class, "of", List.class, Object[].class),
                b.newArray(Object.class, instances));
    }

    private static List<String> classNamesOfKind(List<MutinyInterceptorBuildItem> items, InterceptorKind kind) {
        if (items.isEmpty()) {
            return List.of();
        }
        List<String> result = null;
        for (MutinyInterceptorBuildItem item : items) {
            if (item.kind() == kind) {
                if (result == null) {
                    result = new ArrayList<>();
                }
                result.add(item.className());
            }
        }
        return result == null ? List.of() : List.copyOf(result);
    }
}
