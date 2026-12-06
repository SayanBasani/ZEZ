const { pool } = require("../../src/db");
const { deviceAuth } = require("../../src/middleware/deviceAuth");
const { TriangleChainRepository } = require("./repository");
const { TriangleChainService } = require("./service");
const { triangleChainEvents } = require("./events");
const { createTriangleChainController } = require("./controller");

const repository = new TriangleChainRepository(pool);
const service = new TriangleChainService(repository, triangleChainEvents);
const router = createTriangleChainController({
  service,
  events: triangleChainEvents,
  authMiddleware: deviceAuth,
});

async function initializeTriangleChainSchema() {
  await repository.init();
}

module.exports = {
  router,
  repository,
  service,
  events: triangleChainEvents,
  initializeTriangleChainSchema,
};
