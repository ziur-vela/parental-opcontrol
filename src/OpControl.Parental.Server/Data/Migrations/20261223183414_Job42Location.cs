using System;
using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace OpControl.Parental.Server.Data.Migrations
{
    /// <inheritdoc />
    public partial class Job42Location : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            // Co-parents and pending invites that held the full pre-Location permission set
            // gain the new Location permission; limited permissions are left untouched.
            migrationBuilder.Sql("UPDATE \"AspNetUsers\" SET \"Permissions\" = \"Permissions\" | 1024 WHERE (\"Permissions\" & 1023) = 1023;");
            migrationBuilder.Sql("UPDATE \"Invitations\" SET \"Permissions\" = \"Permissions\" | 1024 WHERE (\"Permissions\" & 1023) = 1023;");
            migrationBuilder.AddColumn<string>(
                name: "LocationMapStyleDarkUrl",
                table: "ServerSettings",
                type: "character varying(500)",
                maxLength: 500,
                nullable: true);

            migrationBuilder.AddColumn<string>(
                name: "LocationMapStyleLightUrl",
                table: "ServerSettings",
                type: "character varying(500)",
                maxLength: 500,
                nullable: true);

            migrationBuilder.AddColumn<bool>(
                name: "Location",
                table: "PushPreferences",
                type: "boolean",
                nullable: false,
                defaultValue: true);

            migrationBuilder.AddColumn<int>(
                name: "LocationHistoryDays",
                table: "FamilySettings",
                type: "integer",
                nullable: false,
                defaultValue: 30);

            migrationBuilder.AddColumn<bool>(
                name: "MutedLocation",
                table: "AlertPreferences",
                type: "boolean",
                nullable: false,
                defaultValue: false);

            migrationBuilder.CreateTable(
                name: "DeviceLocationSettings",
                columns: table => new
                {
                    DeviceId = table.Column<Guid>(type: "uuid", nullable: false),
                    FamilyId = table.Column<Guid>(type: "uuid", nullable: false),
                    ChildId = table.Column<Guid>(type: "uuid", nullable: false),
                    Enabled = table.Column<bool>(type: "boolean", nullable: false),
                    PermissionState = table.Column<string>(type: "character varying(24)", maxLength: 24, nullable: false),
                    LocationServiceEnabled = table.Column<bool>(type: "boolean", nullable: false),
                    IsMock = table.Column<bool>(type: "boolean", nullable: false),
                    LastLatitude = table.Column<double>(type: "double precision", nullable: true),
                    LastLongitude = table.Column<double>(type: "double precision", nullable: true),
                    LastAccuracyMeters = table.Column<double>(type: "double precision", nullable: true),
                    LastSpeedMps = table.Column<double>(type: "double precision", nullable: true),
                    LastBatteryPercent = table.Column<int>(type: "integer", nullable: true),
                    LastCharging = table.Column<bool>(type: "boolean", nullable: true),
                    LastSource = table.Column<string>(type: "character varying(16)", maxLength: 16, nullable: true),
                    LastIsMock = table.Column<bool>(type: "boolean", nullable: true),
                    LastRecordedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: true),
                    LastReceivedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: true),
                    StatusUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: true),
                    LowBatteryAlerted = table.Column<bool>(type: "boolean", nullable: false),
                    LastAlertedIssue = table.Column<string>(type: "character varying(24)", maxLength: 24, nullable: true),
                    UpdatedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: false)
                },
                constraints: table =>
                {
                    table.PrimaryKey("PK_DeviceLocationSettings", x => x.DeviceId);
                });

            migrationBuilder.CreateTable(
                name: "LocationCommands",
                columns: table => new
                {
                    Id = table.Column<Guid>(type: "uuid", nullable: false),
                    FamilyId = table.Column<Guid>(type: "uuid", nullable: false),
                    ChildId = table.Column<Guid>(type: "uuid", nullable: false),
                    DeviceId = table.Column<Guid>(type: "uuid", nullable: false),
                    Kind = table.Column<string>(type: "character varying(24)", maxLength: 24, nullable: false),
                    Status = table.Column<string>(type: "character varying(16)", maxLength: 16, nullable: false),
                    RequestedByParentId = table.Column<Guid>(type: "uuid", nullable: true),
                    RequestedByName = table.Column<string>(type: "character varying(120)", maxLength: 120, nullable: false),
                    CreatedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: false),
                    ExpiresUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: false),
                    SentUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: true),
                    AcceptedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: true),
                    CompletedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: true),
                    ResultDetail = table.Column<string>(type: "character varying(300)", maxLength: 300, nullable: true),
                    LiveUntilUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: true)
                },
                constraints: table =>
                {
                    table.PrimaryKey("PK_LocationCommands", x => x.Id);
                });

            migrationBuilder.CreateTable(
                name: "LocationPlaceEvents",
                columns: table => new
                {
                    Id = table.Column<Guid>(type: "uuid", nullable: false),
                    FamilyId = table.Column<Guid>(type: "uuid", nullable: false),
                    ChildId = table.Column<Guid>(type: "uuid", nullable: false),
                    DeviceId = table.Column<Guid>(type: "uuid", nullable: false),
                    PlaceId = table.Column<Guid>(type: "uuid", nullable: false),
                    PlaceName = table.Column<string>(type: "character varying(80)", maxLength: 80, nullable: false),
                    Kind = table.Column<string>(type: "character varying(16)", maxLength: 16, nullable: false),
                    OccurredUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: false),
                    ReceivedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: false),
                    AlertSent = table.Column<bool>(type: "boolean", nullable: false)
                },
                constraints: table =>
                {
                    table.PrimaryKey("PK_LocationPlaceEvents", x => x.Id);
                });

            migrationBuilder.CreateTable(
                name: "LocationPlaces",
                columns: table => new
                {
                    Id = table.Column<Guid>(type: "uuid", nullable: false),
                    FamilyId = table.Column<Guid>(type: "uuid", nullable: false),
                    ChildId = table.Column<Guid>(type: "uuid", nullable: false),
                    Name = table.Column<string>(type: "character varying(80)", maxLength: 80, nullable: false),
                    Icon = table.Column<string>(type: "character varying(24)", maxLength: 24, nullable: false),
                    CenterLatitude = table.Column<double>(type: "double precision", nullable: false),
                    CenterLongitude = table.Column<double>(type: "double precision", nullable: false),
                    RadiusMeters = table.Column<int>(type: "integer", nullable: false),
                    IsEnabled = table.Column<bool>(type: "boolean", nullable: false),
                    AlertOnArrive = table.Column<bool>(type: "boolean", nullable: false),
                    AlertOnLeave = table.Column<bool>(type: "boolean", nullable: false),
                    CreatedByParentId = table.Column<Guid>(type: "uuid", nullable: true),
                    CreatedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: false),
                    UpdatedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: false)
                },
                constraints: table =>
                {
                    table.PrimaryKey("PK_LocationPlaces", x => x.Id);
                });

            migrationBuilder.CreateTable(
                name: "LocationPlaceStates",
                columns: table => new
                {
                    DeviceId = table.Column<Guid>(type: "uuid", nullable: false),
                    PlaceId = table.Column<Guid>(type: "uuid", nullable: false),
                    FamilyId = table.Column<Guid>(type: "uuid", nullable: false),
                    Inside = table.Column<bool>(type: "boolean", nullable: false),
                    CandidateKind = table.Column<string>(type: "character varying(16)", maxLength: 16, nullable: true),
                    CandidateCount = table.Column<int>(type: "integer", nullable: false),
                    LastPointRecordedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: true),
                    UpdatedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: false)
                },
                constraints: table =>
                {
                    table.PrimaryKey("PK_LocationPlaceStates", x => new { x.DeviceId, x.PlaceId });
                });

            migrationBuilder.CreateTable(
                name: "LocationPoints",
                columns: table => new
                {
                    Id = table.Column<Guid>(type: "uuid", nullable: false),
                    FamilyId = table.Column<Guid>(type: "uuid", nullable: false),
                    ChildId = table.Column<Guid>(type: "uuid", nullable: false),
                    DeviceId = table.Column<Guid>(type: "uuid", nullable: false),
                    ClientId = table.Column<string>(type: "character varying(80)", maxLength: 80, nullable: false),
                    Latitude = table.Column<double>(type: "double precision", nullable: false),
                    Longitude = table.Column<double>(type: "double precision", nullable: false),
                    AccuracyMeters = table.Column<double>(type: "double precision", nullable: false),
                    SpeedMps = table.Column<double>(type: "double precision", nullable: true),
                    BatteryPercent = table.Column<int>(type: "integer", nullable: true),
                    Charging = table.Column<bool>(type: "boolean", nullable: true),
                    Source = table.Column<string>(type: "character varying(16)", maxLength: 16, nullable: false),
                    IsMock = table.Column<bool>(type: "boolean", nullable: false),
                    RecordedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: false),
                    ReceivedUtc = table.Column<DateTime>(type: "timestamp with time zone", nullable: false)
                },
                constraints: table =>
                {
                    table.PrimaryKey("PK_LocationPoints", x => x.Id);
                });

            migrationBuilder.CreateIndex(
                name: "IX_DeviceLocationSettings_ChildId",
                table: "DeviceLocationSettings",
                column: "ChildId");

            migrationBuilder.CreateIndex(
                name: "IX_DeviceLocationSettings_FamilyId",
                table: "DeviceLocationSettings",
                column: "FamilyId");

            migrationBuilder.CreateIndex(
                name: "IX_LocationCommands_DeviceId_Status_ExpiresUtc",
                table: "LocationCommands",
                columns: new[] { "DeviceId", "Status", "ExpiresUtc" });

            migrationBuilder.CreateIndex(
                name: "IX_LocationCommands_FamilyId_CreatedUtc",
                table: "LocationCommands",
                columns: new[] { "FamilyId", "CreatedUtc" });

            migrationBuilder.CreateIndex(
                name: "IX_LocationPlaceEvents_DeviceId_OccurredUtc",
                table: "LocationPlaceEvents",
                columns: new[] { "DeviceId", "OccurredUtc" });

            migrationBuilder.CreateIndex(
                name: "IX_LocationPlaceEvents_FamilyId_ChildId_OccurredUtc",
                table: "LocationPlaceEvents",
                columns: new[] { "FamilyId", "ChildId", "OccurredUtc" });

            migrationBuilder.CreateIndex(
                name: "IX_LocationPlaces_FamilyId_ChildId",
                table: "LocationPlaces",
                columns: new[] { "FamilyId", "ChildId" });

            migrationBuilder.CreateIndex(
                name: "IX_LocationPlaceStates_FamilyId",
                table: "LocationPlaceStates",
                column: "FamilyId");

            migrationBuilder.CreateIndex(
                name: "IX_LocationPoints_DeviceId_ClientId",
                table: "LocationPoints",
                columns: new[] { "DeviceId", "ClientId" },
                unique: true);

            migrationBuilder.CreateIndex(
                name: "IX_LocationPoints_DeviceId_RecordedUtc",
                table: "LocationPoints",
                columns: new[] { "DeviceId", "RecordedUtc" });

            migrationBuilder.CreateIndex(
                name: "IX_LocationPoints_FamilyId_ChildId_RecordedUtc",
                table: "LocationPoints",
                columns: new[] { "FamilyId", "ChildId", "RecordedUtc" });

            migrationBuilder.CreateIndex(
                name: "IX_LocationPoints_ReceivedUtc",
                table: "LocationPoints",
                column: "ReceivedUtc");
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropTable(
                name: "DeviceLocationSettings");

            migrationBuilder.DropTable(
                name: "LocationCommands");

            migrationBuilder.DropTable(
                name: "LocationPlaceEvents");

            migrationBuilder.DropTable(
                name: "LocationPlaces");

            migrationBuilder.DropTable(
                name: "LocationPlaceStates");

            migrationBuilder.DropTable(
                name: "LocationPoints");

            migrationBuilder.DropColumn(
                name: "LocationMapStyleDarkUrl",
                table: "ServerSettings");

            migrationBuilder.DropColumn(
                name: "LocationMapStyleLightUrl",
                table: "ServerSettings");

            migrationBuilder.DropColumn(
                name: "Location",
                table: "PushPreferences");

            migrationBuilder.DropColumn(
                name: "LocationHistoryDays",
                table: "FamilySettings");

            migrationBuilder.DropColumn(
                name: "MutedLocation",
                table: "AlertPreferences");
        }
    }
}
