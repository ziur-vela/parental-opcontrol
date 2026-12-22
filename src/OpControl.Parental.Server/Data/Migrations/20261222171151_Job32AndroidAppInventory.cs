using System;
using Microsoft.EntityFrameworkCore.Migrations;

#nullable disable

namespace OpControl.Parental.Server.Data.Migrations
{
    /// <inheritdoc />
    public partial class Job32AndroidAppInventory : Migration
    {
        /// <inheritdoc />
        protected override void Up(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.AddColumn<string>(
                name: "IconPngBase64",
                table: "InstalledApps",
                type: "character varying(32768)",
                maxLength: 32768,
                nullable: true);

            migrationBuilder.AddColumn<DateTime>(
                name: "InstalledUtc",
                table: "InstalledApps",
                type: "timestamp with time zone",
                nullable: true);

            migrationBuilder.AddColumn<bool>(
                name: "IsSystem",
                table: "InstalledApps",
                type: "boolean",
                nullable: false,
                defaultValue: false);
        }

        /// <inheritdoc />
        protected override void Down(MigrationBuilder migrationBuilder)
        {
            migrationBuilder.DropColumn(
                name: "IconPngBase64",
                table: "InstalledApps");

            migrationBuilder.DropColumn(
                name: "InstalledUtc",
                table: "InstalledApps");

            migrationBuilder.DropColumn(
                name: "IsSystem",
                table: "InstalledApps");
        }
    }
}
