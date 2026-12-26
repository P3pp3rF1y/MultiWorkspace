package net.p3pp3rf1y.devclientautomation.regression.actions;

import com.google.gson.JsonObject;

import java.util.Set;

public final class PeerRunAction extends TypedRegressionAction<PeerRunAction.Arguments> {
	record Arguments(JsonObject request, Set<String> dependencies) {
	}

	public PeerRunAction() {
		super("peer.action", "1", Set.of("minecraft:client"));
	}

	@Override
	protected Arguments parseArguments(JsonObject args, String description) {
		requireOnly(args, Set.of("action", "args"), description);
		String action = requireString(args, "action", description);
		if (args.has("args") && !args.get("args").isJsonObject()) {
			throw new IllegalArgumentException("Peer action args must be an object on " + description);
		}
		JsonObject actionArgs = args.has("args") ? args.getAsJsonObject("args").deepCopy() : new JsonObject();
		RegressionActionInvocation invocation = RegressionPeer.bind(action, actionArgs, description);
		JsonObject request = new JsonObject();
		request.addProperty("action", action);
		request.add("args", actionArgs);
		return new Arguments(request, invocation.dependencies());
	}

	@Override
	protected Set<String> dependencies(Arguments arguments) {
		return arguments.dependencies();
	}

	@Override
	protected RegressionActionExecution start(RegressionExecutionContext context, Arguments arguments) {
		JsonObject request = arguments.request().deepCopy();
		request.addProperty("runId", context.runId());
		var response = RegressionPeer.send(context.peerPort(), request);
		return new TickRegressionActionExecution(context) {
			@Override
			public RegressionActionProgress tick() {
				if (!response.isDone()) {
					return RegressionActionProgress.WAITING;
				}
				JsonObject result = response.join();
				JsonObject comparison = result.getAsJsonObject("expectedActual");
				if (comparison != null && comparison.has("expected") && comparison.has("actual")) {
					observe(comparison.get("expected"), comparison.get("actual"));
				}
				return RegressionPeer.readResult(result, this::fail, this::failAssertion);
			}
		};
	}
}
